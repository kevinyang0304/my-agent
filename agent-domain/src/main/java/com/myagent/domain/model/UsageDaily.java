package com.myagent.domain.model;

import java.time.LocalDate;

/**
 * 用户按日用量。唯一键 (user_id, stat_date)，写入采用自增 upsert。
 */
public record UsageDaily(
        String userId,
        LocalDate statDate,
        int callCount,
        long promptTokens,
        long completionTokens) {

    public long totalTokens() {
        return promptTokens + completionTokens;
    }
}
