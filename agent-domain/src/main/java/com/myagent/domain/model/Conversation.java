package com.myagent.domain.model;

import com.myagent.domain.enums.ConversationStatus;

import java.time.Instant;

/**
 * 会话。归属关系是一切查询的强制过滤条件，仓储实现必须在 SQL 层带上 user_id。
 */
public record Conversation(
        String id,
        String userId,
        String title,
        String modelName,
        ConversationStatus status,
        Instant createdAt,
        Instant updatedAt) {
}
