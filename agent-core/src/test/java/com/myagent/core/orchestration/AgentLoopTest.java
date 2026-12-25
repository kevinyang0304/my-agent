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

    /**
     * 每个用例结束后关闭工具执行器的线程池，避免虚拟线程池跨用例泄漏。
     * <p><b>注意：</b>必须判空，因为部分用例在构造执行器之前就失败时这里会拿到 null。
     */
    @AfterEach
    void tearDown() {
        if (toolExecutor != null) {
            toolExecutor.shutdown();
        }
    }

    /**
     * 组装一个只注册回声工具的执行器，并把它挂到实例字段上供 tearDown 回收。
     * <p><b>注意：</b>每次调用都会新建线程池并覆盖字段，用例中多次调用会泄漏前一个执行器；
     * 另外 ObjectProvider 必须打桩 orderedStream，注册表按容器顺序遍历工具。
     *
     * @return 注册了回声工具的执行器
     */
    @SuppressWarnings("unchecked")
    private ToolExecutor buildExecutor() {
        ObjectProvider<Tool> provider = mock(ObjectProvider.class);
        when(provider.orderedStream()).thenAnswer(invocation -> Stream.of(echoTool()));
        toolExecutor = new ToolExecutor(new ToolRegistry(provider), audits::add, PROPS, CLOCK);
        return toolExecutor;
    }

    /**
     * 构造一个永远成功的回声工具，让循环能够走完"模型要工具 → 执行 → 再问模型"的完整链路。
     * <p><b>注意：</b>Schema 里把 additionalProperties 设为 true 且不要求必填参数，
     * 这样测试里的空 JSON 调用不会被参数校验拦下，避免用例耦合到无关分支。
     *
     * @return 立即可成功的工具实现
     */
    private static Tool echoTool() {
        return new Tool() {
            /**
             * 提供宽松的描述符，不限制任何入参。
             *
             * @return 测试用描述符
             */
            @Override
            public ToolDescriptor descriptor() {
                return new ToolDescriptor("test_tool", "回声工具，仅供单元测试使用",
                        Map.of("type", "object", "properties", Map.of(), "additionalProperties", true),
                        ToolRiskLevel.L0, 1000, true, true, 1);
            }

            /**
             * 忽略入参直接返回成功结果，本用例只关心循环能否把结果回填给模型。
             *
             * @param context   执行上下文，本桩不使用
             * @param arguments 工具参数，本桩不使用
             * @return 固定成功结果
             */
            @Override
            public ToolResult execute(ToolContext context, Map<String, Object> arguments) {
                return ToolResult.ok(Map.of("echo", "ok"), "工具执行结果: ok");
            }
        };
    }

    /**
     * 构造一轮最小可用的模型请求，工具列表留空以避免干扰循环计数。
     *
     * @return 测试用模型请求
     */
    private static ModelRequest request() {
        return new ModelRequest("test-model", List.of(ModelMessage.user("帮我查一下")), List.of(), 0.7, 512);
    }

    /**
     * 组装被测的 Agent 循环，护栏与行为参数都取自测试常量。
     * <p><b>注意：</b>每次调用都会新建一个执行器并覆盖字段，前一个执行器的线程池不会自动关闭，
     * 若一个用例内多次调用请改为复用同一实例。
     *
     * @param gateway 模型网关桩，决定每轮返回工具调用还是最终文本
     * @return 可直接 run 的循环实例
     */
    private AgentLoop loop(ModelGateway gateway) {
        return new AgentLoop(gateway, buildExecutor(), new Guardrail(PROPS), PROPS, CLOCK);
    }

    /**
     * 验证"模型发起工具调用 → 执行 → 回填结果再问模型 → 得到最终答案"的完整两轮链路。
     * <p><b>注意：</b>这里断言 usage 合计 27（两轮 prompt 与 completion 之和），一旦循环开始对同一次
     * 工具调用重复计费，这个数字会立刻变大，可作为用量结算的回归哨兵；事件顺序也参与断言，
     * 因为前端依赖 TOOL_START 在 TOOL_END 之前、TEXT 最后到达。
     */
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

    /**
     * 验证模型反复发起完全相同的工具调用时只真正执行一次，避免重复副作用与 token 浪费。
     * <p><b>注意：</b>网关每轮都返回同一工具调用，因此循环会一直跑到 maxSteps 才停止，
     * 断言的 steps 直接取自 PROPS.maxSteps；调整步数上限不会让本用例失败，但会改变耗时。
     */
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

    /**
     * 验证模型直接给出文本时不触发工具执行，也不产生任何审计记录。
     */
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

    /**
     * 验证模型既无文本也无工具调用时循环仍给出非空兜底文案，避免前端收到空回答。
     */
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
