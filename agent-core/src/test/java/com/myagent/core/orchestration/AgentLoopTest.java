package com.myagent.core.orchestration;

import com.myagent.core.config.AgentProperties;
import com.myagent.core.model.AgentEvent;
import com.myagent.core.model.ModelMessage;
import com.myagent.core.model.ModelRequest;
import com.myagent.core.model.ModelResult;
import com.myagent.core.model.ToolCallSpec;
import com.myagent.core.port.out.ModelGateway;
import com.myagent.core.tool.executor.ToolExecutor;
import com.myagent.core.tool.registry.ToolRegistry;
import com.myagent.core.tool.spi.Tool;
import com.myagent.core.tool.spi.ToolContext;
import com.myagent.core.tool.spi.ToolDescriptor;
import com.myagent.core.tool.spi.ToolResult;
import com.myagent.core.tool.spi.ToolRiskLevel;
import com.myagent.domain.model.ToolCallLog;
import com.myagent.domain.value.TokenUsage;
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
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AgentLoopTest {

    private static final AgentProperties PROPS = new AgentProperties(3, 3, 60_000, 1500, 20, 30, 200);
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
    private static final ToolContext CONTEXT =
            ToolContext.of("user-1", "conv-1", "trace-1", Instant.parse("2026-01-01T00:00:30Z"));

    private final List<ToolCallLog> audits = new CopyOnWriteArrayList<>();
    private ToolExecutor toolExecutor;

    @AfterEach
    void tearDown() {
        if (toolExecutor != null) {
            toolExecutor.shutdown();
        }
    }

    @SuppressWarnings("unchecked")
    private ToolExecutor buildExecutor() {
        ObjectProvider<Tool> provider = mock(ObjectProvider.class);
        when(provider.orderedStream()).thenAnswer(invocation -> Stream.of(echoTool()));
        toolExecutor = new ToolExecutor(new ToolRegistry(provider), audits::add, PROPS, CLOCK);
        return toolExecutor;
    }

    private static Tool echoTool() {
        return new Tool() {
            @Override
            public ToolDescriptor descriptor() {
                return new ToolDescriptor("test_tool", "回声工具，仅供单元测试使用",
                        Map.of("type", "object", "properties", Map.of(), "additionalProperties", true),
                        ToolRiskLevel.L0, 1000, true, true, 1);
            }

            @Override
            public ToolResult execute(ToolContext context, Map<String, Object> arguments) {
                return ToolResult.ok(Map.of("echo", "ok"), "工具执行结果: ok");
            }
        };
    }

    private static ModelRequest request() {
        return new ModelRequest("test-model", List.of(ModelMessage.user("帮我查一下")), List.of(), 0.7, 512);
    }

    private AgentLoop loop(ModelGateway gateway) {
        return new AgentLoop(gateway, buildExecutor(), new Guardrail(PROPS), PROPS, CLOCK);
    }

    @Test
    @DisplayName("模型发起工具调用后回填结果并给出最终答案")
    void shouldExecuteToolThenAnswer() {
        AtomicInteger round = new AtomicInteger();
        ModelGateway gateway = (modelRequest, onDelta) -> {
            if (round.incrementAndGet() == 1) {
                return new ModelResult(
                        List.of(new ToolCallSpec("call_1", "test_tool", "{}")),
                        new TokenUsage(10, 5),
                        "tool_calls");
            }
            onDelta.accept("处理完成");
            return new ModelResult(List.of(), new TokenUsage(8, 4), "stop");
        };

        List<AgentEvent> events = new CopyOnWriteArrayList<>();
        AgentLoopResult result = loop(gateway).run(request(), CONTEXT, events::add);

        assertThat(result.answer()).isEqualTo("处理完成");
        assertThat(result.toolInvocations()).isEqualTo(1);
        assertThat(result.steps()).isEqualTo(2);
        assertThat(result.usage().total()).isEqualTo(27);
        assertThat(events).extracting(AgentEvent::type)
                .containsExactly(AgentEvent.TYPE_TOOL_START, AgentEvent.TYPE_TOOL_END, AgentEvent.TYPE_TEXT);
        assertThat(audits).hasSize(1);
    }

    @Test
    @DisplayName("相同工具与参数重复调用只执行一次")
    void shouldSkipDuplicateToolCall() {
        ModelGateway gateway = (modelRequest, onDelta) -> {
            onDelta.accept("继续处理");
            return new ModelResult(
                    List.of(new ToolCallSpec("call_1", "test_tool", "{}")),
                    new TokenUsage(5, 2),
                    "tool_calls");
        };

        List<AgentEvent> events = new CopyOnWriteArrayList<>();
        AgentLoopResult result = loop(gateway).run(request(), CONTEXT, events::add);

        assertThat(result.toolInvocations()).isEqualTo(1);
        assertThat(result.steps()).isEqualTo(PROPS.maxSteps());
        assertThat(events.stream().filter(e -> AgentEvent.TYPE_TOOL_START.equals(e.type())).count()).isEqualTo(1);
    }

    @Test
    @DisplayName("模型直接回答时不触发任何工具")
    void shouldSkipToolWhenModelAnswersDirectly() {
        ModelGateway gateway = (modelRequest, onDelta) -> {
            onDelta.accept("你好");
            return new ModelResult(List.of(), new TokenUsage(3, 2), "stop");
        };

        AgentLoopResult result = loop(gateway).run(request(), CONTEXT, e -> {
        });

        assertThat(result.answer()).isEqualTo("你好");
        assertThat(result.toolInvocations()).isZero();
        assertThat(result.steps()).isEqualTo(1);
        assertThat(audits).isEmpty();
    }

    @Test
    @DisplayName("模型始终不输出文本时给出兜底文案")
    void shouldProvideFallbackAnswer() {
        ModelGateway gateway = (modelRequest, onDelta) ->
                new ModelResult(List.of(), TokenUsage.ZERO, "stop");

        AgentLoopResult result = loop(gateway).run(request(), CONTEXT, e -> {
        });

        assertThat(result.answer()).isNotBlank();
    }
}
