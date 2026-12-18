package com.myagent.domain.repository;

import com.myagent.domain.model.UsageDaily;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * 用量仓储。increment 必须实现为原子自增 upsert，避免并发丢数。
 */
public interface UsageRepository {

    void increment(String userId, LocalDate statDate, int callCount, long promptTokens, long completionTokens, Instant now);

    Optional<UsageDaily> find(String userId, LocalDate statDate);

    List<UsageDaily> range(String userId, LocalDate from, LocalDate to);
}
