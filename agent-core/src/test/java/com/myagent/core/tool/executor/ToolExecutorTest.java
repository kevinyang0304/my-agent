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

    @AfterEach
    void tearDown() {
        if (executor != null) {
            executor.shutdown();
        }
    }

    @SuppressWarnings("unchecked")
    private ToolRegistry register(Tool tool) {
        ObjectProvider<Tool> provider = mock(ObjectProvider.class);
        when(provider.orderedStream()).thenAnswer(invocation -> Stream.of(tool));
        return new ToolRegistry(provider);
    }

    private void initExecutor(Tool tool) {
        ToolRegistry registry = register(tool);
        executor = new ToolExecutor(registry, audits::add, PROPS, CLOCK);
    }

    private static Tool tool(ToolResult result, long timeoutMs, ToolRiskLevel risk, boolean idempotent) {
        return new Tool() {
            @Override
            public ToolDescriptor descriptor() {
                return new ToolDescriptor("test_tool", "测试工具，仅供单元测试使用",
                        Map.of("type", "object",
                                "properties", Map.of("x", Map.of("type", "integer")),
                                "required", List.of("x")),
                        risk, timeoutMs, idempotent, true, 1);
            }

            @Override
            public ToolResult execute(ToolContext context, Map<String, Object> arguments) {
                return result;
            }
        };
    }

    private static Tool slowTool(long sleepMs) {
        return new Tool() {
            @Override
            public ToolDescriptor descriptor() {
                return new ToolDescriptor("test_tool", "慢工具，用于验证超时",
                        Map.of("type", "object",
                                "properties", Map.of("x", Map.of("type", "integer")),
                                "required", List.of("x")),
                        ToolRiskLevel.L0, sleepMs, true, true, 1);
            }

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

    @Test
    @DisplayName("参数不满足 Schema 时拒绝执行且不触达工具")
    void shouldRejectInvalidArguments() {
        initExecutor(tool(ToolResult.ok(Map.of(), "ok"), 1000, ToolRiskLevel.L0, true));

        ToolResult result = executor.execute(CONTEXT, new ToolCallSpec("call-1", "test_tool", "{\"x\":\"abc\"}"));

        assertThat(result.errorCode()).isEqualTo(ToolErrorCode.PARAM_INVALID.name());
        assertThat(result.errorMessage()).contains("x");
        assertThat(audits.getFirst().status()).isEqualTo(ToolCallStatus.FAILED);
    }

    @Test
    @DisplayName("非合法 JSON 参数被拦截")
    void shouldRejectBrokenJson() {
        initExecutor(tool(ToolResult.ok(Map.of(), "ok"), 1000, ToolRiskLevel.L0, true));

        ToolResult result = executor.execute(CONTEXT, new ToolCallSpec("call-1", "test_tool", "not-json"));

        assertThat(result.errorCode()).isEqualTo(ToolErrorCode.PARAM_INVALID.name());
    }

    @Test
    @DisplayName("写操作未确认时要求确认")
    void shouldRequireConfirmationForWriteTool() {
        initExecutor(tool(ToolResult.ok(Map.of(), "ok"), 1000, ToolRiskLevel.L2, true));

        ToolResult result = executor.execute(CONTEXT, new ToolCallSpec("call-1", "test_tool", "{\"x\":1}"));

        assertThat(result.errorCode()).isEqualTo(ToolErrorCode.NEED_CONFIRMATION.name());
    }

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

    @Test
    @DisplayName("超过截止时间直接判定超时")
    void shouldRejectWhenDeadlinePassed() {
        initExecutor(tool(ToolResult.ok(Map.of(), "ok"), 1000, ToolRiskLevel.L0, true));
        ToolContext expired = ToolContext.of("user-1", "conv-1", "trace-1", CLOCK.instant().minusSeconds(1));

        ToolResult result = executor.execute(expired, new ToolCallSpec("call-1", "test_tool", "{\"x\":1}"));

        assertThat(result.errorCode()).isEqualTo(ToolErrorCode.TIMEOUT.name());
    }
}
