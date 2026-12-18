package com.myagent.domain.model;

import com.myagent.domain.enums.UserStatus;

import java.time.Instant;

/**
 * 用户账户。承载配额与状态，是数据权限过滤的根节点。
 */
public record UserAccount(
        String id,
        String username,
        String passwordHash,
        String nickname,
        UserStatus status,
        int dailyTokenQuota,
        Instant createdAt,
        Instant updatedAt) {
}
