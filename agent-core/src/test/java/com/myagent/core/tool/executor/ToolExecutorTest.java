package com.myagent.core.tool.executor;

import com.myagent.core.config.AgentProperties;
import com.myagent.core.model.ToolCallSpec;
import com.myagent.core.tool.registry.ToolRegistry;
import com.myagent.core.tool.spi.Tool;
import com.myagent.core.tool.spi.ToolContext;
import com.myagent.core.tool.spi.ToolDescriptor;
import com.myagent.core.tool.spi.ToolErrorCode;
import com.myagent.core.tool.spi.ToolResult;
import com.myagent.core.tool.spi.ToolRiskLevel;
import com.myagent.domain.enums.ToolCallStatus;
import com.myagent.domain.model.ToolCallLog;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ToolExecutorTest {

    private static final AgentProperties PROPS = new AgentProperties(5, 3, 60_000, 100, 20, 30, 200);
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
    private static final ToolContext CONTEXT =
            ToolContext.of("user-1", "conv-1", "trace-1", Instant.parse("2026-01-01T00:01:00Z"));

    private final List<ToolCallLog> audits = new CopyOnWriteArrayList<>();
    private ToolExecutor executor;

    /**
     * 每个用例结束后关闭执行器的线程池，避免虚拟线程池在测试进程里泄漏。
     * <p><b>注意：</b>executor 可能因为用例在构造前就失败而为 null，必须判空，否则 tearDown 抛出的空指针会掩盖真正的断言失败。
     */
    @AfterEach
    void tearDown() {
        if (executor != null) {
            executor.shutdown();
        }
    }

    /**
     * 用 Mockito 伪造 ObjectProvider，让注册表只看到被测的那一个工具。
     * <p><b>注意：</b>必须打桩 orderedStream 而不是 stream，注册表按容器顺序遍历；
     * 打错方法会得到空流，注册表里一个工具都没有，后续用例会退化成"工具不存在"的假通过。
     *
     * @param tool 唯一要被注册的工具实例
     * @return 只含该工具的注册表
     */
    @SuppressWarnings("unchecked")
    private ToolRegistry register(Tool tool) {
        ObjectProvider<Tool> provider = mock(ObjectProvider.class);
        when(provider.orderedStream()).thenAnswer(invocation -> Stream.of(tool));
        return new ToolRegistry(provider);
    }

    /**
     * 组装被测执行器，把审计记录收集到内存列表以便断言。
     * <p><b>注意：</b>这里用的是方法引用 audits::add，捕获的是同一个列表实例，
     * 若改成 new CopyOnWriteArrayList<>() 会得到另一份列表，审计断言永远为空。
     *
     * @param tool 本次用例要注册的工具
     */
    private void initExecutor(Tool tool) {
        ToolRegistry registry = register(tool);
        executor = new ToolExecutor(registry, audits::add, PROPS, CLOCK);
    }

    /**
     * 构造一个行为可控的工具桩：返回固定结果，风险等级、超时与幂等标记可参数化。
     * <p><b>注意：</b>工具名固定为 test_tool 且描述符里的 Schema 要求必填 x，因此各用例传参必须带 x，
     * 否则会先被参数校验拦下，测不到想要验证的分支。
     *
     * @param result     工具被调用时返回的结果
     * @param timeoutMs  工具声明的超时毫秒数
     * @param risk       风险等级，决定是否需要确认
     * @param idempotent 是否幂等，false 时执行器会强制要求 idempotencyKey
     * @return 仅用于测试的工具实现
     */
    private static Tool tool(ToolResult result, long timeoutMs, ToolRiskLevel risk, boolean idempotent) {
        return new Tool() {
            /**
             * 提供被测执行器需要的描述符，参数只有必填的整数 x。
             *
             * @return 测试用描述符
             */
            @Override
            public ToolDescriptor descriptor() {
                return new ToolDescriptor("test_tool", "测试工具，仅供单元测试使用",
                        Map.of("type", "object",
                                "properties", Map.of("x", Map.of("type", "integer")),
                                "required", List.of("x")),
                        risk, timeoutMs, idempotent, true, 1);
            }

            /**
             * 直接返回预设结果，不关心入参，用于单独验证执行管道的各个分支。
             *
             * @param context   执行上下文，本桩不使用
             * @param arguments 工具参数，本桩不使用
             * @return 构造时传入的固定结果
             */
            @Override
            public ToolResult execute(ToolContext context, Map<String, Object> arguments) {
                return result;
            }
        };
    }

    /**
     * 构造一个会真睡眠的工具，用来触发执行器的等待超时分支。
     * <p><b>注意：</b>睡眠时长同时被写成工具超时，因此等待时长与工具自身超时相等，
     * 用例依赖"恰好超时"的竞态结果，睡眠时间设得过短会变成偶发失败。
     *
     * @param sleepMs 睡眠毫秒数，同时作为工具声明的超时
     * @return 会阻塞指定时长的工具实现
     */
    private static Tool slowTool(long sleepMs) {
        return new Tool() {
            /**
             * 描述符里把超时写成与睡眠时长相同，风险等级为 L0 以免被确认校验提前拦下。
             *
             * @return 测试用描述符
             */
            @Override
            public ToolDescriptor descriptor() {
                return new ToolDescriptor("test_tool", "慢工具，用于验证超时",
                        Map.of("type", "object",
                                "properties", Map.of("x", Map.of("type", "integer")),
                                "required", List.of("x")),
                        ToolRiskLevel.L0, sleepMs, true, true, 1);
            }

            /**
             * 阻塞指定时长后返回成功，用于让执行器的 future.get 抛出 TimeoutException。
             * <p><b>注意：</b>捕获 InterruptedException 后必须恢复中断标记，否则执行器发出的 cancel(true) 会被吞掉，
             * 线程池关闭时无法及时退出。
             *
             * @param context   执行上下文，本桩不使用
             * @param arguments 工具参数，本桩不使用
             * @return 睡眠结束后的成功结果
             */
            @Override
            public ToolResult execute(ToolContext context, Map<String, Object> arguments) {
                try {
                    Thread.sleep(sleepMs);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return ToolResult.ok(Map.of(), "done");
            }
        };
    }

    /**
     * 验证模型调用不存在的工具时返回 TOOL_NOT_FOUND，并把审计状态记为 REJECTED 而不是 FAILED。
     */
    @Test
    @DisplayName("工具不存在时返回 TOOL_NOT_FOUND 并落审计")
    void shouldRejectUnknownTool() {
        initExecutor(tool(ToolResult.ok(Map.of(), "ok"), 1000, ToolRiskLevel.L0, true));

        ToolResult result = executor.execute(CONTEXT, new ToolCallSpec("call-1", "missing_tool", "{}"));

        assertThat(result.success()).isFalse();
        assertThat(result.errorCode()).isEqualTo(ToolErrorCode.TOOL_NOT_FOUND.name());
        assertThat(audits).hasSize(1);
        assertThat(audits.getFirst().status()).isEqualTo(ToolCallStatus.REJECTED);
    }

    /**
     * 验证运行时被禁用的工具无法执行，即使它仍能通过名称解析。
     */
    @Test
    @DisplayName("工具被禁用时拒绝执行")
    void shouldRejectDisabledTool() {
        Tool tool = tool(ToolResult.ok(Map.of(), "ok"), 1000, ToolRiskLevel.L0, true);
        ToolRegistry registry = register(tool);
        registry.setEnabled("test_tool", false);
        executor = new ToolExecutor(registry, audits::add, PROPS, CLOCK);

        ToolResult result = executor.execute(CONTEXT, new ToolCallSpec("call-1", "test_tool", "{\"x\":1}"));

        assertThat(result.errorCode()).isEqualTo(ToolErrorCode.TOOL_DISABLED.name());
    }

    /**
     * 验证参数类型不符合 Schema 时被拦截，且错误信息点名了出错的参数。
     */
    @Test
    @DisplayName("参数不满足 Schema 时拒绝执行且不触达工具")
    void shouldRejectInvalidArguments() {
        initExecutor(tool(ToolResult.ok(Map.of(), "ok"), 1000, ToolRiskLevel.L0, true));

        ToolResult result = executor.execute(CONTEXT, new ToolCallSpec("call-1", "test_tool", "{\"x\":\"abc\"}"));

        assertThat(result.errorCode()).isEqualTo(ToolErrorCode.PARAM_INVALID.name());
        assertThat(result.errorMessage()).contains("x");
        assertThat(audits.getFirst().status()).isEqualTo(ToolCallStatus.FAILED);
    }

    /**
     * 验证模型给出非法 JSON 串时不会抛解析异常，而是转成参数错误回填。
     */
    @Test
    @DisplayName("非合法 JSON 参数被拦截")
    void shouldRejectBrokenJson() {
        initExecutor(tool(ToolResult.ok(Map.of(), "ok"), 1000, ToolRiskLevel.L0, true));

        ToolResult result = executor.execute(CONTEXT, new ToolCallSpec("call-1", "test_tool", "not-json"));

        assertThat(result.errorCode()).isEqualTo(ToolErrorCode.PARAM_INVALID.name());
    }

    /**
     * 验证 L2 写工具在上下文未确认时被拦下，返回 NEED_CONFIRMATION 等待用户授权。
     * <p><b>注意：</b>用例复用静态 CONTEXT，其 confirmed 恒为 false，因此这里只能验证"未确认"路径，
     * 已确认路径由幂等键用例用自建的 confirmed 上下文覆盖。
     */
    @Test
    @DisplayName("写操作未确认时要求确认")
    void shouldRequireConfirmationForWriteTool() {
        initExecutor(tool(ToolResult.ok(Map.of(), "ok"), 1000, ToolRiskLevel.L2, true));

        ToolResult result = executor.execute(CONTEXT, new ToolCallSpec("call-1", "test_tool", "{\"x\":1}"));

        assertThat(result.errorCode()).isEqualTo(ToolErrorCode.NEED_CONFIRMATION.name());
    }

    /**
     * 验证非幂等写工具在缺少 idempotencyKey 时被拒绝。
     */
    @Test
    @DisplayName("非幂等写操作缺少幂等键时拒绝执行")
    void shouldRequireIdempotencyKey() {
        initExecutor(tool(ToolResult.ok(Map.of(), "ok"), 1000, ToolRiskLevel.L2, false));
        ToolContext confirmed = new ToolContext("user-1", "conv-1", "trace-1",
                Instant.parse("2026-01-01T00:01:00Z"), true, "zh-CN");

        ToolResult result = executor.execute(confirmed, new ToolCallSpec("call-1", "test_tool", "{\"x\":1}"));

        assertThat(result.errorCode()).isEqualTo(ToolErrorCode.PARAM_INVALID.name());
        assertThat(result.errorMessage()).contains("idempotencyKey");
    }

    /**
     * 验证工具执行超过等待时长时被中断，返回 TIMEOUT 且审计状态为 TIMEOUT。
     * <p><b>注意：</b>慢工具睡眠 2000ms，而固定 CLOCK 让剩余预算充足，因此走的是 future.get 超时分支而不是 deadline 分支；
     * 该用例依赖真实时间，属于偏慢的用例，不要在没有充分理由时继续加长睡眠。
     */
    @Test
    @DisplayName("执行超时被中断并记录 TIMEOUT")
    void shouldTimeout() {
        ObjectProvider<Tool> provider = mock(ObjectProvider.class);
        when(provider.orderedStream()).thenAnswer(invocation -> Stream.of(slowTool(2000)));
        executor = new ToolExecutor(new ToolRegistry(provider), audits::add, PROPS, CLOCK);

        ToolResult result = executor.execute(CONTEXT, new ToolCallSpec("call-1", "test_tool", "{\"x\":1}"));

        assertThat(result.errorCode()).isEqualTo(ToolErrorCode.TIMEOUT.name());
        assertThat(audits.getFirst().status()).isEqualTo(ToolCallStatus.TIMEOUT);
    }

    /**
     * 验证超长回填文本按 token 预算被裁剪，并给出"已截断"提示。
     * <p><b>注意：</b>是否触发裁剪取决于 PROPS 里的 toolResultTokenBudget 与 2000 字文本的估算值之比，
     * 调大该预算后本用例会失效，需要同步加长构造文本。
     */
    @Test
    @DisplayName("超长结果按 token 预算裁剪")
    void shouldTruncateLongOutput() {
        String longText = "结果数据".repeat(500);
        initExecutor(tool(ToolResult.ok(Map.of(), longText), 1000, ToolRiskLevel.L0, true));

        ToolResult result = executor.execute(CONTEXT, new ToolCallSpec("call-1", "test_tool", "{\"x\":1}"));

        assertThat(result.success()).isTrue();
        assertThat(result.truncated()).isTrue();
        assertThat(result.displayText()).isNotEmpty();
        assertThat(result.displayText()).contains("已截断");
    }

    /**
     * 验证成功调用会写一条审计，且链路 ID 被正确透传、参数摘要非空。
     * <p><b>注意：</b>审计里存的是参数与结果的摘要而非原文，因此这里只能断言非空，无法反查具体参数。
     */
    @Test
    @DisplayName("成功调用写入审计且耗时非负")
    void shouldAuditSuccessfulCall() {
        initExecutor(tool(ToolResult.ok(Map.of("v", 1), "ok"), 1000, ToolRiskLevel.L0, true));

        ToolResult result = executor.execute(CONTEXT, new ToolCallSpec("call-1", "test_tool", "{\"x\":1}"));

        assertThat(result.success()).isTrue();
        assertThat(result.latencyMs()).isNotNegative();
        assertThat(audits).hasSize(1);
        ToolCallLog log = audits.getFirst();
        assertThat(log.toolName()).isEqualTo("test_tool");
        assertThat(log.status()).isEqualTo(ToolCallStatus.SUCCESS);
        assertThat(log.traceId()).isEqualTo("trace-1");
        assertThat(log.argsDigest()).isNotBlank();
    }

    /**
     * 验证整轮对话预算已耗尽时，工具根本不被提交执行就直接判超时。
     * <p><b>注意：</b>deadline 取固定 CLOCK 的前 1 秒，因此剩余时长为负；如果实现里加了 Math.max 兜底，
     * 本用例会从"直接超时"退化成"真的执行一次"，等于失去了对过期请求的拦截。
     */
    @Test
    @DisplayName("超过截止时间直接判定超时")
    void shouldRejectWhenDeadlinePassed() {
        initExecutor(tool(ToolResult.ok(Map.of(), "ok"), 1000, ToolRiskLevel.L0, true));
        ToolContext expired = ToolContext.of("user-1", "conv-1", "trace-1", CLOCK.instant().minusSeconds(1));

        ToolResult result = executor.execute(expired, new ToolCallSpec("call-1", "test_tool", "{\"x\":1}"));

        assertThat(result.errorCode()).isEqualTo(ToolErrorCode.TIMEOUT.name());
    }
}
