package com.myagent.core.model;

import com.myagent.core.tool.spi.ToolDescriptor;

import java.util.List;

/**
 * 模型请求。tools 为空时不传工具定义，避免无谓的 token 消耗。
 * <p><b>注意：</b>tools 用空列表而不是 null 表达「无工具」，实现层据此决定是否下发 tools 字段；
 * maxTokens 是输出侧上限，与上下文窗口无关，把它当成上下文预算会导致长对话被莫名截断。
 *
 * @param model       本次请求使用的模型名，通常取自会话级配置
 * @param messages    完整消息序列，首条应为 system，顺序即是协议语义，不可任意重排
 * @param tools       本轮可用的工具定义，空列表表示不下发工具，语义上不为 null
 * @param temperature 采样温度，越大越发散
 * @param maxTokens   本轮允许生成的最大 token 数（输出上限）
 */
public record ModelRequest(
        String model,
        List<ModelMessage> messages,
        List<ToolDescriptor> tools,
        double temperature,
        int maxTokens) {

    /**
     * 用新的消息序列派生出请求副本，供 AgentLoop 每步回填工具结果后继续推理。
     * <p><b>注意：</b>内部执行 List.copyOf 做防御性复制，传入 null 或含 null 元素的列表会立刻抛 NPE；
     * 该方法处在每步循环的热路径上，消息越长复制成本越高，不要在循环里无意义地重复派生。
     * 原请求不会被修改，model、tools 与采样参数全部沿用。
     *
     * @param newMessages 本轮要发送的完整消息列表，不能为 null 且不能含 null 元素
     * @return 新的不可变请求实例，其余字段与原请求一致
     */
    public ModelRequest withMessages(List<ModelMessage> newMessages) {
        return new ModelRequest(model, List.copyOf(newMessages), tools, temperature, maxTokens);
    }

    /**
     * 去掉工具定义，派生一个纯文本推理用的请求副本。
     * <p><b>注意：</b>用于收尾总结或降级重试，避免每步重复下发工具定义白烧 token；
     * 调用后模型不能再发起工具调用，若该轮需要模型断言事实，应当保留工具而不是去掉。
     * 返回的是新实例，原请求因不可变而不受影响。
     *
     * @return tools 为空列表的新请求，model、messages 与采样参数沿用原值
     */
    public ModelRequest withoutTools() {
        return new ModelRequest(model, messages, List.of(), temperature, maxTokens);
    }
}
