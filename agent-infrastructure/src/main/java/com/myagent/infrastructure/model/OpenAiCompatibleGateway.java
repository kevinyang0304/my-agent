package com.myagent.infrastructure.model;

import com.fasterxml.jackson.databind.JsonNode;
import com.myagent.common.JsonUtils;
import com.myagent.common.TextUtils;
import com.myagent.core.config.ModelProperties;
import com.myagent.core.model.ModelException;
import com.myagent.core.model.ModelMessage;
import com.myagent.core.model.ModelRequest;
import com.myagent.core.model.ModelResult;
import com.myagent.core.model.ToolCallSpec;
import com.myagent.core.port.out.ModelGateway;
import com.myagent.core.tool.spi.ToolDescriptor;
import com.myagent.domain.value.TokenUsage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * OpenAI 兼容协议网关。负责：请求组装、SSE 流式解析、工具调用增量聚合、用量采集、失败重试。
 * 仅在尚未向用户输出任何文本时允许重试，避免重复输出。
 */
@Component
public class OpenAiCompatibleGateway implements ModelGateway {

    private static final Logger log = LoggerFactory.getLogger(OpenAiCompatibleGateway.class);

    private final ModelProperties properties;
    private final HttpClient httpClient;

    /**
     * 校验模型接入配置并构建可复用的 HTTP 客户端。
     * <p><b>注意：</b>HttpClient 内部自带连接池与 TLS 会话缓存，必须作为单例长期存活，
     * 千万不要在每次请求里 new 一个，否则连接无法复用且会堆积线程与文件描述符；
     * 启动期就快速失败，是为了避免把"配置缺失"拖到线上首次对话才以 401/404 的形式暴露。
     *
     * @param properties 模型接入参数，baseUrl/apiKey/model 三项任一为空都会导致启动失败
     * @throws IllegalStateException 缺少必要配置且应用无法提供模型能力时抛出，由 Spring 启动流程中断启动
     */
    public OpenAiCompatibleGateway(ModelProperties properties) {
        if (!TextUtils.hasText(properties.baseUrl())
                || !TextUtils.hasText(properties.apiKey())
                || !TextUtils.hasText(properties.model())) {
            throw new IllegalStateException(
                    "模型配置不完整：必须设置 MODEL_BASE_URL、MODEL_API_KEY、MODEL_NAME 三个配置项");
        }
        this.properties = properties;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(properties.connectTimeoutMs()))
                .build();
    }

    /**
     * 执行一次流式对话，按可重试语义做有限次重试，文本增量实时回调给上层。
     * <p><b>注意：</b>重试的安全性完全依赖 {@code doStream} 返回的可重试标志：一旦已经向用户推送过文本，
     * 重试就会造成重复输出，所以只有"未产生任何输出"的失败才被标记为可重试；
     * 该方法是同步阻塞的，会占住当前线程直到流结束，只能放在虚拟线程等可大量并发的执行体里调用；
     * 重试间隔由 {@code backoff} 以 sleep 实现，期间不会响应取消信号。
     *
     * @param request     本轮模型请求，包含消息、工具定义与采样参数
     * @param onTextDelta 文本增量回调，每收到一段 content 立即触发，不得为 null
     * @return 流结束后的聚合结果，含工具调用、用量与结束原因
     * @throws ModelException 当所有尝试均失败、或失败被判定为不可重试时抛出，携带是否可重试的语义
     */
    @Override
    public ModelResult stream(ModelRequest request, Consumer<String> onTextDelta) {
        log.info("ModelRequest: " + JsonUtils.toJson(request));
        int maxAttempts = Math.max(1, properties.maxRetries() + 1);
        ModelException lastError = null;
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                return doStream(request, onTextDelta);
            } catch (ModelException e) {
                lastError = e;
                if (!e.retryable() || attempt >= maxAttempts) {
                    throw e;
                }
                log.warn("模型调用失败，准备第 {} 次重试，原因: {}", attempt, e.getMessage());
                backoff(attempt);
            }
        }
        throw lastError == null ? new ModelException("模型调用失败", false, null) : lastError;
    }

    /**
     * 发起单次 HTTP 流式请求，逐行解析 SSE 事件并聚合工具调用增量。
     * <p><b>注意：</b>这里必须区分"服务端失败"和"客户端断连"两种中断：body 解析失败才包装成
     * ModelException，而 onTextDelta 回调内部抛出的异常要求原样冒泡，一旦把它也吞进 ModelException，
     * 断连信号会变成可重试的模型故障，触发无意义的重试并掩盖真实原因；
     * JDK 的 {@code HttpResponse.BodyHandlers.ofLines()} 在读取阶段出错时抛的是 UncheckedIOException
     * 而非 IOException，不会命中下面的 catch，重试与否实际由已输出文本的标记决定；
     * usage 只有在 {@code stream_options.include_usage} 的末尾分片才会出现，供应商不返回时用量保持
     * {@code TokenUsage.ZERO}，计费口径会静默少算。
     *
     * @param request     本轮模型请求，请求体由 buildBody 组装
     * @param onTextDelta 文本增量回调，回调抛出的异常会被直接透传给调用方
     * @return 聚合结果，工具调用按分片顺序合并，finishReason 在流被截断时为 null
     * @throws ModelException 连接失败（可重试）、HTTP 状态异常（5xx/429 可重试）或响应解析失败时抛出
     */
    private ModelResult doStream(ModelRequest request, Consumer<String> onTextDelta) {
        HttpRequest httpRequest = HttpRequest.newBuilder()
                .uri(URI.create(chatCompletionsUri()))
                .timeout(Duration.ofMillis(properties.readTimeoutMs()))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + properties.apiKey())
                .POST(HttpRequest.BodyPublishers.ofString(buildBody(request), StandardCharsets.UTF_8))
                .build();

        HttpResponse<Stream<String>> response;
        try {
            response = httpClient.send(httpRequest, HttpResponse.BodyHandlers.ofLines());
        } catch (IOException e) {
            throw new ModelException("连接模型服务失败: " + e.getMessage(), true, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ModelException("模型调用被中断", false, e);
        }

        if (response.statusCode() >= 400) {
            String errorBody = safeReadBody(response.body());
            boolean retryable = response.statusCode() >= 500 || response.statusCode() == 429;
            throw new ModelException("模型服务返回状态 " + response.statusCode() + ": " + errorBody, retryable, null);
        }

        ToolCallAccumulator accumulator = new ToolCallAccumulator();
        TokenUsage usage = TokenUsage.ZERO;
        String finishReason = null;
        boolean emitted = false;

        try (Stream<String> lines = response.body()) {
            Iterator<String> iterator = lines.iterator();
            int i = 1;
            while (iterator.hasNext()) {
                String line = iterator.next();
                log.info("HttpResponse line{}: {}", i++, line);
                if (!line.startsWith("data:")) {
                    continue;
                }
                String data = line.substring(5).trim();
                if (data.isEmpty()) {
                    continue;
                }
                if ("[DONE]".equals(data)) {
                    break;
                }
                JsonNode node = JsonUtils.mapper().readTree(data);
                JsonNode choices = node.path("choices");
                if (choices.isArray() && !choices.isEmpty()) {
                    JsonNode choice = choices.get(0);
                    JsonNode delta = choice.path("delta");
                    String content = delta.path("content").isNull() ? null : delta.path("content").asText(null);
                    if (content != null && !content.isEmpty()) {
                        emitted = true;
                        onTextDelta.accept(content);
                    }
                    JsonNode toolCalls = delta.path("tool_calls");
                    if (toolCalls.isArray()) {
                        toolCalls.forEach(accumulator::accept);
                    }
                    String reason = choice.path("finish_reason").asText(null);
                    if (reason != null) {
                        finishReason = reason;
                    }
                }
                JsonNode usageNode = node.path("usage");
                if (usageNode.isObject()) {
                    usage = new TokenUsage(
                            usageNode.path("prompt_tokens").asInt(0),
                            usageNode.path("completion_tokens").asInt(0));
                }
            }
        } catch (IOException e) {
            // 只包装响应解析/读取失败；onTextDelta 回调抛出的异常（如客户端断开）必须原样冒泡，
            // 不能被误判为模型故障，否则会触发无意义的重试并吞掉断连信号。
            throw new ModelException("解析模型流式响应失败: " + e.getMessage(), !emitted, e);
        }

        return new ModelResult(accumulator.build(), usage, finishReason);
    }

    /**
     * 把内部请求模型翻译成 OpenAI chat/completions 的 JSON 请求体。
     * <p><b>注意：</b>模型名、温度、max_tokens 全部取自 ModelRequest 而不是注入的 ModelProperties，
     * 也就是说改配置里的 app.model.* 只影响启动校验，不会改变已由上层组装好的请求；
     * 必须显式带 {@code stream_options.include_usage} 才能在流末尾拿到用量，否则统计恒为 0；
     * tools 为空时不写该字段，避免为无工具场景白付一段 schema 的 token。
     *
     * @param request 上层组装的模型请求
     * @return 可直接序列化的请求体 Map，字段顺序固定以便日志比对
     */
    private String buildBody(ModelRequest request) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", request.model());
        body.put("stream", true);
        body.put("stream_options", Map.of("include_usage", true));
        body.put("temperature", request.temperature());
        body.put("max_tokens", request.maxTokens());
        body.put("messages", request.messages().stream().map(this::toOpenAiMessage).toList());
        if (request.tools() != null && !request.tools().isEmpty()) {
            body.put("tools", request.tools().stream().map(this::toOpenAiTool).toList());
        }
        return JsonUtils.toJson(body);
    }

    /**
     * 将内部消息结构转换为 OpenAI 消息结构，处理工具调用与工具结果两种特殊角色。
     * <p><b>注意：</b>content 为 null 时直接不写该字段而不是写 null——带 tool_calls 的 assistant 消息
     * 若 content 显式为 null，部分供应商会返回 400；tool_call_id 必须与上一轮 assistant 消息里
     * tool_calls 的 id 严格一致，否则模型端无法把结果与调用配对。
     *
     * @param message 内部模型消息
     * @return OpenAI 协议下的单条消息 Map
     */
    private Map<String, Object> toOpenAiMessage(ModelMessage message) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("role", message.role());
        if (message.content() != null) {
            result.put("content", message.content());
        }
        if (message.toolCallId() != null) {
            result.put("tool_call_id", message.toolCallId());
        }
        if (message.toolCalls() != null && !message.toolCalls().isEmpty()) {
            List<Map<String, Object>> toolCalls = new ArrayList<>();
            for (ToolCallSpec call : message.toolCalls()) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("id", call.id());
                item.put("type", "function");
                item.put("function", Map.of("name", call.name(), "arguments", call.arguments()));
                toolCalls.add(item);
            }
            result.put("tool_calls", toolCalls);
        }
        return result;
    }

    /**
     * 将工具描述符转换为 OpenAI 的 function 工具声明。
     * <p><b>注意：</b>parameterSchema 必须本身就是 JSON Schema 结构的 Map，这里只是原样透传，
     * 不做任何校验或转换；描述文本直接进入提示词，等于把工具元数据暴露给模型，写描述时不要带内部实现细节。
     *
     * @param descriptor 工具描述符，含名称、说明与参数 Schema
     * @return OpenAI 协议下的工具声明 Map
     */
    private Map<String, Object> toOpenAiTool(ToolDescriptor descriptor) {
        Map<String, Object> function = new LinkedHashMap<>();
        function.put("name", descriptor.name());
        function.put("description", descriptor.description());
        function.put("parameters", descriptor.parameterSchema());
        Map<String, Object> tool = new LinkedHashMap<>();
        tool.put("type", "function");
        tool.put("function", function);
        return tool;
    }

    /**
     * 拼接完整的 chat/completions 地址，兼容 baseUrl 结尾带斜杠的写法。
     * <p><b>注意：</b>这里手工修剪尾部斜杠再拼接，不能换成 {@code URI.resolve}：当 baseUrl 带路径前缀
     * （如网关的 {@code https://host/openai/v1/}）时，resolve 会把最后一段替换掉，导致前缀丢失。
     *
     * @return 完整请求 URL，恒以 {@code /chat/completions} 结尾
     */
    private String chatCompletionsUri() {
        String base = properties.baseUrl();
        if (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base + "/chat/completions";
    }

    /**
     * 尽力读取错误响应体，仅用于日志与异常信息，绝不参与业务判断。
     * <p><b>注意：</b>只取前 10 行并截断到 500 字符，防止异常网关返回整页 HTML 时把日志撑爆；
     * 读取本身失败（包括响应流已关闭）会被吞掉并返回占位文本，因此返回值不能用来判断故障类型。
     *
     * @param body 尚未消费的响应体流，方法内部会关闭它
     * @return 截断后的响应文本；读取失败时返回固定占位说明
     */
    private String safeReadBody(Stream<String> body) {
        try (Stream<String> lines = body) {
            String text = lines.limit(10).collect(Collectors.joining("\n"));
            return TextUtils.truncate(text, 500);
        } catch (RuntimeException e) {
            return "(无法读取错误响应体)";
        }
    }

    /**
     * 按尝试次数做平方退避，缓解供应商侧的瞬时限流。
     * <p><b>注意：</b>sleep 会阻塞当前线程，虚拟线程下成本可接受，但绝不能在平台线程池里放大重试次数；
     * 被中断时只恢复中断标志就返回，不会中止后续重试，因此"用户已取消"不会立刻终止重试链路。
     *
     * @param attempt 当前已失败的尝试序号，从 1 开始，数值越大等待越久
     */
    private void backoff(int attempt) {
        try {
            Thread.sleep(300L * attempt * attempt);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * 工具调用增量聚合器。OpenAI 流式协议中 id/name 通常只在首个分片出现，arguments 分多片到达。
     */
    private static final class ToolCallAccumulator {

        private final Map<Integer, StringBuilder> arguments = new TreeMap<>();
        private final Map<Integer, String> ids = new HashMap<>();
        private final Map<Integer, String> names = new HashMap<>();

        /**
         * 合并单个工具调用分片：id、名称与参数增量分别按 index 归档。
         * <p><b>注意：</b>必须按 index 归位而不是按到达顺序，因为并行工具调用的分片会交错到达；
         * 缺省 index 视为 0 是协议兜底，若供应商既不给 index 又同时返回多个调用，会被错误合并成一个。
         *
         * @param toolCall 流中 delta.tool_calls 数组的单个分片
         */
        void accept(JsonNode toolCall) {
            int index = toolCall.path("index").asInt(0);
            if (toolCall.hasNonNull("id")) {
                ids.put(index, toolCall.get("id").asText());
            }
            JsonNode function = toolCall.path("function");
            if (function.hasNonNull("name")) {
                names.put(index, function.get("name").asText());
            }
            if (function.hasNonNull("arguments")) {
                arguments.computeIfAbsent(index, key -> new StringBuilder())
                        .append(function.get("arguments").asText());
            }
        }

        /**
         * 输出聚合完成的工具调用列表，按 index 升序保证顺序稳定。
         * <p><b>注意：</b>只收集到参数却没收到名称的条目会被静默丢弃——没有函数名无法执行，留着只会在下游报错；
         * id 缺失时用 {@code call_<index>} 兜底，若同一次响应内出现多个缺 id 的调用，
         * 这个兜底值和供应商给的 id 可能撞车，回填给模型时会导致配对错误。
         *
         * @return 可执行的工具调用列表，无有效调用时返回空列表
         */
        List<ToolCallSpec> build() {
            List<ToolCallSpec> result = new ArrayList<>();
            for (Map.Entry<Integer, StringBuilder> entry : arguments.entrySet()) {
                String name = names.get(entry.getKey());
                if (name == null || name.isBlank()) {
                    continue;
                }
                String id = ids.getOrDefault(entry.getKey(), "call_" + entry.getKey());
                result.add(new ToolCallSpec(id, name, entry.getValue().toString()));
            }
            return result;
        }
    }
}
