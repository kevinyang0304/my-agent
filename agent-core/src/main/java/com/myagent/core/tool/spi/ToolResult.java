package com.myagent.core.tool.spi;

/**
 * 工具统一出参。displayText 是回填给模型的内容，必须控制在 token 预算内。
 */
public record ToolResult(
        boolean success,
        Object payload,
        String displayText,
        String errorCode,
        String errorMessage,
        boolean truncated,
        long latencyMs) {

    public static ToolResult ok(Object payload, String displayText) {
        return new ToolResult(true, payload, displayText, null, null, false, 0L);
    }

    public static ToolResult fail(ToolErrorCode code, String message) {
        return new ToolResult(false, null, null, code.name(), message, false, 0L);
    }

    public static ToolResult fail(ToolErrorCode code, String message, long latencyMs) {
        return new ToolResult(false, null, null, code.name(), message, false, latencyMs);
    }

    public ToolResult withLatency(long value) {
        return new ToolResult(success, payload, displayText, errorCode, errorMessage, truncated, value);
    }

    public ToolResult withTruncated(boolean value, String newDisplayText) {
        return new ToolResult(success, payload, newDisplayText, errorCode, errorMessage, value, latencyMs);
    }
}
