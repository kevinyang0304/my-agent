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

    @Override
    public ModelResult stream(ModelRequest request, Consumer<String> onTextDelta) {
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
            while (iterator.hasNext()) {
                String line = iterator.next();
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

    private String chatCompletionsUri() {
        String base = properties.baseUrl();
        if (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base + "/chat/completions";
    }

    private String safeReadBody(Stream<String> body) {
        try (Stream<String> lines = body) {
            String text = lines.limit(10).collect(Collectors.joining("\n"));
            return TextUtils.truncate(text, 500);
        } catch (RuntimeException e) {
            return "(无法读取错误响应体)";
        }
    }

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
