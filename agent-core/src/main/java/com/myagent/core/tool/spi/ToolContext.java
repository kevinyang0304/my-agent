package com.myagent.core.tool.spi;

import java.time.Instant;

/**
 * 工具执行上下文。身份、链路与截止时间都从这里传递，禁止使用静态上下文。
 */
public record ToolContext(
        String userId,
        String conversationId,
        String traceId,
        Instant deadline,
        boolean confirmed,
        String locale) {

    public static ToolContext of(String userId, String conversationId, String traceId, Instant deadline) {
        return new ToolContext(userId, conversationId, traceId, deadline, false, "zh-CN");
    }
}
