package com.myagent.domain.model;

import com.myagent.domain.enums.ToolCallStatus;

import java.time.Instant;

/**
 * 工具调用审计。入参与结果只存摘要，避免敏感数据原样落库。
 */
public record ToolCallLog(
        String id,
        String conversationId,
        String messageId,
        String toolName,
        String argsDigest,
        String resultDigest,
        ToolCallStatus status,
        String errorCode,
        int latencyMs,
        String traceId,
        Instant createdAt) {
}
