package com.myagent.core.orchestration;

import com.myagent.common.BizException;
import com.myagent.common.ErrorCode;
import com.myagent.common.TextUtils;
import com.myagent.core.config.AgentProperties;
import com.myagent.core.model.AgentEvent;
import com.myagent.core.model.ModelMessage;
import com.myagent.core.model.ModelRequest;
import com.myagent.core.model.ModelResult;
import com.myagent.core.model.ToolCallSpec;
import com.myagent.core.port.out.ModelGateway;
import com.myagent.core.tool.executor.ToolExecutor;
import com.myagent.core.tool.spi.ToolContext;
import com.myagent.core.tool.spi.ToolResult;
import com.myagent.domain.value.TokenUsage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Agent 主循环：模型推理 → 工具执行 → 结果回填，直到模型给出最终答案或触达硬约束。
 * 硬约束：最大步数、总超时、单步工具数上限、重复调用检测。
 */
@Component
public class AgentLoop {

    private static final Logger log = LoggerFactory.getLogger(AgentLoop.class);

    private final ModelGateway modelGateway;
    private final ToolExecutor toolExecutor;
    private final Guardrail guardrail;
    private final AgentProperties properties;
    private final Clock clock;

    /**
     * 注入循环所需的协作者。
     * <p><b>注意：</b>Clock 以构造注入方式提供而非直接调用 Instant.now()，是为了让超时判断在测试中可被固定；
     * 生产环境必须注入系统时钟，注入偏差时钟会让总超时预算立即失效（永不超时或立刻超时）。
     *
     * @param modelGateway 模型出站端口，负责流式调用与文本增量回调
     * @param toolExecutor 工具执行器，负责参数解析、校验与单次超时控制
     * @param guardrail    护栏，负责输入校验与工具输出清洗
     * @param properties   编排硬约束配置，步数、总超时、单步工具数都取自这里
     * @param clock        取当前时间的时钟，用于计算 deadline 与逐轮超时判断
     */
    public AgentLoop(ModelGateway modelGateway,
                     ToolExecutor toolExecutor,
                     Guardrail guardrail,
                     AgentProperties properties,
                     Clock clock) {
        this.modelGateway = modelGateway;
        this.toolExecutor = toolExecutor;
        this.guardrail = guardrail;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * 驱动一轮完整的 Agent 推理循环，直到模型给出最终文本或用尽硬约束。
     * 每一步把当前消息序列交给模型，文本增量经回调实时推给前端；若模型返回工具调用，
     * 就按序执行并以 tool 消息把结果回填，再进入下一步推理。
     * <p><b>注意：</b>所有硬约束都在这里兜底：最大步数 5、整轮总超时 60s（优先用 toolContext.deadline，
     * 缺省时按 totalTimeoutMs 计算）、单步工具调用数被 maxParallelTools 截断、同名同参数的重复调用会被跳过并回填提示语。
     * 超时抛出的 BizException 会由上层转成 SSE error 事件，但已经推送给前端的文本无法撤回，
     * 因此客户端断开时调用方必须中断该循环，否则会继续空转烧 token。
     * 本方法不写库、不落审计：消息持久化与用量记账由调用方拿到返回值后完成，异常路径不会有终态对象，
     * 对应的 token 消耗需要靠上游账单兜底。
     *
     * @param request     基础请求，含模型名、初始消息与工具定义；循环内部只派生新实例，不修改入参
     * @param toolContext 工具执行上下文，携带 userId、traceId、deadline 与确认标记，不能为 null
     * @param events      事件消费者，文本增量与工具起止事件都经它推送，不能为 null
     * @return 本轮终态，包含答案文本、累计用量、工具调用次数与实际步数
     * @throws BizException 整轮超出总超时预算时抛出，错误码为 INTERNAL_ERROR
     * @throws com.myagent.core.model.ModelException 模型调用失败且不可重试（或重试次数耗尽）时由网关向上抛出
     */
    public AgentLoopResult run(ModelRequest request, ToolContext toolContext, Consumer<AgentEvent> events) {
        List<ModelMessage> messages = new ArrayList<>(request.messages());
        StringBuilder answer = new StringBuilder();
        TokenUsage totalUsage = TokenUsage.ZERO;
        Set<String> seenCalls = new HashSet<>();
        Instant deadline = toolContext.deadline() != null
                ? toolContext.deadline()
                : clock.instant().plusMillis(properties.totalTimeoutMs());
        int toolInvocations = 0;
        int step = 0;

        while (step < properties.maxSteps()) {
            if (clock.instant().isAfter(deadline)) {
                throw new BizException(ErrorCode.INTERNAL_ERROR, "对话处理超时，请稍后重试");
            }
            step++;

            StringBuilder roundText = new StringBuilder();
            ModelResult result = modelGateway.stream(request.withMessages(messages), delta -> {
                roundText.append(delta);
                answer.append(delta);
                events.accept(AgentEvent.text(delta));
            });
            totalUsage = totalUsage.plus(result.usage());

            if (!result.hasToolCalls()) {
                break;
            }

            List<ToolCallSpec> calls = result.toolCalls().stream()
                    .limit(properties.maxParallelTools())
                    .toList();
            messages.add(ModelMessage.assistantWithToolCalls(roundText.toString(), calls));

            for (ToolCallSpec call : calls) {
                String fingerprint = call.name() + "#" + TextUtils.digest(call.arguments());
                if (!seenCalls.add(fingerprint)) {
                    log.warn("检测到重复工具调用，已跳过 tool={}", call.name());
                    messages.add(ModelMessage.tool(call.id(), call.name(), "相同工具与参数已调用过，请勿重复调用，请直接回答用户。"));
                    continue;
                }

                events.accept(AgentEvent.toolStart(call.id(), call.name()));
                ToolResult toolResult = toolExecutor.execute(toolContext, call);
                toolInvocations++;
                events.accept(AgentEvent.toolEnd(
                        call.id(), call.name(), toolResult.success(), toolResult.errorCode(), toolResult.latencyMs()));

                String content = toolResult.success()
                        ? guardrail.sanitizeToolOutput(toolResult.displayText())
                        : "工具调用失败：" + toolResult.errorMessage();
                messages.add(ModelMessage.tool(call.id(), call.name(), content));
            }
        }

        if (answer.isEmpty()) {
            answer.append("抱歉，本次处理未能在限定步骤内完成，请把问题拆得更具体一些后重试。");
        }
        return new AgentLoopResult(answer.toString(), totalUsage, toolInvocations, step);
    }
}
