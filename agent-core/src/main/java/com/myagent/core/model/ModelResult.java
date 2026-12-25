package com.myagent.core.model;

import com.myagent.domain.value.TokenUsage;

import java.util.List;

/**
 * 单次模型流式调用的聚合结果。文本增量通过回调实时推送，这里只保留终态信息。
 * <p><b>注意：</b>usage 来自上游返回值或本地估算，波动与缺失都很常见，只能用于展示与趋势统计，
 * 不能作为计费或配额扣减的唯一依据（需要以账单侧数据对账）。
 *
 * @param toolCalls    本轮聚合出的工具调用列表，允许为 null 表示无工具调用
 * @param usage        token 用量，可能为 null（上游未返回），不可直接参与计费计算
 * @param finishReason 结束原因，如 stop、length、tool_calls，取值由上游决定，不要硬编码判断
 */
public record ModelResult(
        List<ToolCallSpec> toolCalls,
        TokenUsage usage,
        String finishReason) {

    /**
     * 判断本轮模型响应是否要求执行工具，AgentLoop 据此决定继续循环还是收尾。
     * <p><b>注意：</b>toolCalls 为 null 与空列表都表示没有工具调用，调用方不要直接使用 toolCalls().isEmpty()，
     * 否则会在无工具场景下抛 NPE；返回 false 时循环立即结束，模型给出的文本才是最终答案。
     *
     * @return 存在至少一个工具调用返回 true，否则返回 false
     */
    public boolean hasToolCalls() {
        return toolCalls != null && !toolCalls.isEmpty();
    }
}
