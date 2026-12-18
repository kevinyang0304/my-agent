package com.myagent.core.model;

import com.myagent.domain.value.TokenUsage;

import java.util.List;

/**
 * 单次模型流式调用的聚合结果。文本增量通过回调实时推送，这里只保留终态信息。
 */
public record ModelResult(
        List<ToolCallSpec> toolCalls,
        TokenUsage usage,
        String finishReason) {

    public boolean hasToolCalls() {
        return toolCalls != null && !toolCalls.isEmpty();
    }
}
