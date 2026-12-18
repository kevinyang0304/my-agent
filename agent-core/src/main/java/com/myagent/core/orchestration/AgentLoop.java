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
