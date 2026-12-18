package com.myagent.domain.model;

import com.myagent.domain.enums.MessageRole;

import java.time.Instant;

/**
 * 会话消息。压缩标记用于后续摘要压缩，当前阶段仅保留窗口裁剪。
 */
public record Message(
        String id,
        String conversationId,
        MessageRole role,
        String content,
        int tokenCount,
        boolean compressed,
        Instant createdAt) {
}
