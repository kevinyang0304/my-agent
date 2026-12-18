package com.myagent.core.model;

import java.util.List;

/**
 * 模型消息。结构对齐 OpenAI 协议，assistant 可携带 tool_calls，tool 消息通过 toolCallId 关联。
 */
public record ModelMessage(
        String role,
        String content,
        String toolCallId,
        String toolName,
        List<ToolCallSpec> toolCalls) {

    public static ModelMessage system(String content) {
        return new ModelMessage("system", content, null, null, null);
    }

    public static ModelMessage user(String content) {
        return new ModelMessage("user", content, null, null, null);
    }

    public static ModelMessage assistant(String content) {
        return new ModelMessage("assistant", content, null, null, null);
    }

    public static ModelMessage assistantWithToolCalls(String content, List<ToolCallSpec> toolCalls) {
        return new ModelMessage("assistant", content, null, null, toolCalls);
    }

    public static ModelMessage tool(String toolCallId, String toolName, String content) {
        return new ModelMessage("tool", content, toolCallId, toolName, null);
    }
}
