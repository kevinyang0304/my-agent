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

    /**
     * 注入注册表、审计通道与行为参数，并创建工具执行的虚拟线程池。
     * <p><b>注意：</b>线程池在构造期创建、由 {@link #shutdown()} 关闭，本类必须是单例，重复 new 会泄漏线程池；
     * Clock 用于计算剩余超时预算，必须与上层传入 deadline 的时钟一致，否则会把正常调用误判为超时。
     *
     * @param registry      工具注册表，负责按名称解析与启用状态判断
     * @param auditRecorder 审计记录器，写入工具调用日志
     * @param properties    Agent 行为参数，提供结果回填的 token 预算
     * @param clock         统一时钟，用于把 deadline 换算成剩余毫秒数
     */
    public ToolExecutor(ToolRegistry registry, AuditRecorder auditRecorder, AgentProperties properties, Clock clock) {
        this.registry = registry;
        this.auditRecorder = auditRecorder;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * 执行一次工具调用，按固定管道逐步校验，任何一步不通过都立即短路并落审计。
     * <p><b>注意：</b>管道顺序为 名称解析 → 启用校验 → JSON 解析 → JSON Schema 校验 → 风险确认 → 幂等校验 → 超时执行 →
     * 结果裁剪 → 审计 → 错误转换，每一步的失败都返回 ToolResult 而绝不抛异常，因为模型需要读到错误原因才能自我纠正；
     * 权限校验不在本方法内，L1 工具必须自己用 context.userId() 做数据过滤，漏做即越权；限流由 service 层前置完成。
     * 另外 confirm 只对 L2/L3 生效，跳过它会绕过所有写操作的人工闸门。
     *
     * @param context 执行上下文，携带用户身份、链路 ID、截止时间与是否已确认
     * @param call    模型发起的工具调用，含调用 ID、工具名与原始 JSON 参数串
     * @return 统一出参，含错误码、裁剪后的回填文本与实测耗时，永不为 null
     */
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

    /**
     * 计算本次调用真正可用的等待时长，取工具自身超时与整轮对话剩余时间的较小值。
     * <p><b>注意：</b>deadline 为 null 表示不限整轮预算，直接使用工具超时；剩余时间已耗尽时返回非正数，
     * 调用方据此在提交任务前就判定超时，避免白白占用一个虚拟线程；不要在这里做 Math.max 兜底，
     * 把负数改成正数会让已经过期的请求继续执行，进而拖垮整轮对话。
     *
     * @param context       执行上下文，其 deadline 可能为 null
     * @param toolTimeoutMs 工具声明自身的超时毫秒数
     * @return 实际等待的毫秒数，已过期时小于等于 0
     */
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
     * <p><b>注意：</b>字符上限取 budget * 2 且不低于 200，只是按"1 token 约 2 个字符"粗估，中文会比英文更早触顶；
     * 这里只替换 displayText 不动 payload，且失败结果原样返回，因为错误提示本身很短、截断反而丢掉纠正线索。
     *
     * @param result 工具返回的原始结果，失败或回填文本为 null 时不做处理
     * @return 未超预算时原样返回，否则返回标记 truncated 并追加截断提示的新结果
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

    /**
     * 所有出口的唯一收口点：补写耗时、落一条审计、再把结果交给调用方。
     * <p><b>注意：</b>任何分支都必须经过本方法，否则审计会缺行、统计不到失败率；
     * 审计失败只记 warn 不抛出，因为审计是旁路，不能因为写日志失败就让模型侧拿不到工具结果；
     * 参数与结果都经过 digest 摘要后落盘，禁止改成存原文，否则会把用户隐私与工具返回全文写进日志。
     *
     * @param context    执行上下文，提供会话 ID 与链路 ID
     * @param call       原始工具调用，用于记录工具名与参数摘要
     * @param result     待返回的结果，会被补上实测耗时
     * @param startNanos 进入 execute 时的时间戳，用于计算毫秒级耗时
     * @return 带耗时且已完成审计的结果，与入参不是同一个对象
     */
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

    /**
     * 把工具错误码映射成审计用的调用状态，便于按状态做统计与告警。
     * <p><b>注意：</b>被管道拦下的 TOOL_NOT_FOUND、TOOL_DISABLED、PERMISSION_DENIED、NEED_CONFIRMATION 归为 REJECTED 而非 FAILED，
     * 因为它们是策略性拒绝、不是故障；新增错误码时必须同步这里，否则会掉进 FAILED 拉高故障率告警。
     *
     * @param result 已完成的结果，其 success 与 errorCode 决定映射结果
     * @return 成功为 SUCCESS，超时为 TIMEOUT，策略性拒绝为 REJECTED，其余为 FAILED
     */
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

    /**
     * 容器关闭时终止执行线程池，避免进程退出被挂住的工具调用拖住。
     * <p><b>注意：</b>shutdownNow 只会对响应中断的工具生效，sleep 或阻塞 IO 里吞掉 InterruptedException 的工具仍会继续跑完，
     * 因此工具实现必须正确传播中断；本方法不可重入地重复调用，关闭后再提交任务会抛 RejectedExecutionException。
     */
    @PreDestroy
    public void shutdown() {
        pool.shutdownNow();
    }
}
