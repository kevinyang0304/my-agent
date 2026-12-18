package com.myagent.core.tool.executor;

import com.myagent.common.BizException;
import com.myagent.common.Ids;
import com.myagent.common.JsonUtils;
import com.myagent.common.TextUtils;
import com.myagent.common.TokenEstimator;
import com.myagent.core.config.AgentProperties;
import com.myagent.core.model.ToolCallSpec;
import com.myagent.core.port.out.AuditRecorder;
import com.myagent.core.tool.registry.ToolRegistry;
import com.myagent.core.tool.spi.Tool;
import com.myagent.core.tool.spi.ToolContext;
import com.myagent.core.tool.spi.ToolDescriptor;
import com.myagent.core.tool.spi.ToolErrorCode;
import com.myagent.core.tool.spi.ToolResult;
import com.myagent.domain.enums.ToolCallStatus;
import com.myagent.domain.model.ToolCallLog;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * 工具执行器。所有工具调用的唯一入口，固定执行管道：
 * 解析 → 启用校验 → 参数校验 → 确认校验 → 幂等校验 → 超时执行 → 结果裁剪 → 审计。
 */
@Component
public class ToolExecutor {

    private static final Logger log = LoggerFactory.getLogger(ToolExecutor.class);

    private final ToolRegistry registry;
    private final AuditRecorder auditRecorder;
    private final AgentProperties properties;
    private final Clock clock;
    private final ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor();

    public ToolExecutor(ToolRegistry registry, AuditRecorder auditRecorder, AgentProperties properties, Clock clock) {
        this.registry = registry;
        this.auditRecorder = auditRecorder;
        this.properties = properties;
        this.clock = clock;
    }

    public ToolResult execute(ToolContext context, ToolCallSpec call) {
        long startNanos = System.nanoTime();

        Tool tool = registry.resolve(call.name()).orElse(null);
        if (tool == null) {
            return finish(context, call, ToolResult.fail(ToolErrorCode.TOOL_NOT_FOUND, "工具不存在: " + call.name()), startNanos);
        }
        if (!registry.isEnabled(call.name())) {
            return finish(context, call, ToolResult.fail(ToolErrorCode.TOOL_DISABLED, "工具当前不可用: " + call.name()), startNanos);
        }

        Map<String, Object> arguments;
        try {
            arguments = JsonUtils.toMap(call.arguments());
        } catch (RuntimeException e) {
            return finish(context, call, ToolResult.fail(ToolErrorCode.PARAM_INVALID, "参数不是合法 JSON"), startNanos);
        }

        ToolDescriptor descriptor = tool.descriptor();
        List<String> errors = SchemaValidator.validate(descriptor.parameterSchema(), arguments);
        if (!errors.isEmpty()) {
            return finish(context, call, ToolResult.fail(ToolErrorCode.PARAM_INVALID, String.join("；", errors)), startNanos);
        }
        if (descriptor.riskLevel().requiresConfirmation() && !context.confirmed()) {
            return finish(context, call, ToolResult.fail(ToolErrorCode.NEED_CONFIRMATION, "该操作需要用户确认后才能执行"), startNanos);
        }
        if (!descriptor.idempotent()) {
            Object idempotencyKey = arguments.get("idempotencyKey");
            if (!(idempotencyKey instanceof String key) || key.isBlank()) {
                return finish(context, call, ToolResult.fail(ToolErrorCode.PARAM_INVALID, "写操作必须提供 idempotencyKey"), startNanos);
            }
        }

        long waitMs = resolveTimeoutMillis(context, descriptor.timeoutMs());
        if (waitMs <= 0) {
            return finish(context, call, ToolResult.fail(ToolErrorCode.TIMEOUT, "执行超时，请缩小查询范围"), startNanos);
        }

        Future<ToolResult> future = pool.submit(() -> tool.execute(context, arguments));
        try {
            ToolResult raw = future.get(waitMs, TimeUnit.MILLISECONDS);
            return finish(context, call, truncate(raw), startNanos);
        } catch (TimeoutException e) {
            future.cancel(true);
            return finish(context, call, ToolResult.fail(ToolErrorCode.TIMEOUT, "执行超时，请缩小查询范围"), startNanos);
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof BizException bizException) {
                return finish(context, call, ToolResult.fail(ToolErrorCode.UPSTREAM_ERROR, bizException.getMessage()), startNanos);
            }
            log.warn("工具执行异常 tool={} traceId={}", call.name(), context.traceId(), cause);
            return finish(context, call, ToolResult.fail(ToolErrorCode.INTERNAL_ERROR, "工具执行异常，请稍后重试"), startNanos);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return finish(context, call, ToolResult.fail(ToolErrorCode.INTERNAL_ERROR, "工具执行被中断"), startNanos);
        }
    }

    private long resolveTimeoutMillis(ToolContext context, long toolTimeoutMs) {
        Instant deadline = context.deadline();
        if (deadline == null) {
            return toolTimeoutMs;
        }
        long remaining = Duration.between(clock.instant(), deadline).toMillis();
        return Math.min(toolTimeoutMs, remaining);
    }

    /**
     * 按 token 预算裁剪回填内容，避免单次工具结果挤占上下文。
     */
    private ToolResult truncate(ToolResult result) {
        if (!result.success() || result.displayText() == null) {
            return result;
        }
        int budget = properties.toolResultTokenBudget();
        if (TokenEstimator.estimate(result.displayText()) <= budget) {
            return result;
        }
        int maxChars = Math.max(200, budget * 2);
        String truncated = TextUtils.truncate(result.displayText(), maxChars);
        return result.withTruncated(true, truncated + "\n[结果过长已截断，请缩小查询范围后重试]");
    }

    private ToolResult finish(ToolContext context, ToolCallSpec call, ToolResult result, long startNanos) {
        long latencyMs = (System.nanoTime() - startNanos) / 1_000_000L;
        ToolResult withLatency = result.withLatency(latencyMs);
        try {
            auditRecorder.record(new ToolCallLog(
                    Ids.newId(),
                    context.conversationId(),
                    null,
                    call.name(),
                    TextUtils.digest(call.arguments()),
                    TextUtils.digest(withLatency.displayText() != null ? withLatency.displayText() : withLatency.errorMessage()),
                    toStatus(withLatency),
                    withLatency.errorCode(),
                    (int) latencyMs,
                    context.traceId(),
                    clock.instant()));
        } catch (RuntimeException e) {
            log.warn("工具审计写入失败 tool={} traceId={}", call.name(), context.traceId(), e);
        }
        return withLatency;
    }

    private ToolCallStatus toStatus(ToolResult result) {
        if (result.success()) {
            return ToolCallStatus.SUCCESS;
        }
        String code = result.errorCode();
        if (ToolErrorCode.TIMEOUT.name().equals(code)) {
            return ToolCallStatus.TIMEOUT;
        }
        if (ToolErrorCode.NEED_CONFIRMATION.name().equals(code)
                || ToolErrorCode.PERMISSION_DENIED.name().equals(code)
                || ToolErrorCode.TOOL_DISABLED.name().equals(code)
                || ToolErrorCode.TOOL_NOT_FOUND.name().equals(code)) {
            return ToolCallStatus.REJECTED;
        }
        return ToolCallStatus.FAILED;
    }

    @PreDestroy
    public void shutdown() {
        pool.shutdownNow();
    }
}
