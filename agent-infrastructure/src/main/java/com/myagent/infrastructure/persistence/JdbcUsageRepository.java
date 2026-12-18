package com.myagent.infrastructure.persistence;

import com.myagent.common.Ids;
import com.myagent.domain.model.UsageDaily;
import com.myagent.domain.repository.UsageRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * 用量仓储实现。写入使用原子 upsert，保证并发下不丢计数。
 */
@Repository
public class JdbcUsageRepository implements UsageRepository {

    private static final RowMapper<UsageDaily> ROW_MAPPER = (rs, rowNum) -> new UsageDaily(
            rs.getString("user_id"),
            rs.getDate("stat_date").toLocalDate(),
            rs.getInt("call_count"),
            rs.getLong("prompt_tokens"),
            rs.getLong("completion_tokens"));

    private final JdbcTemplate jdbcTemplate;

    public JdbcUsageRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void increment(String userId, LocalDate statDate, int callCount, long promptTokens, long completionTokens, Instant now) {
        jdbcTemplate.update("""
                        INSERT INTO usage_daily
                            (id, user_id, stat_date, call_count, prompt_tokens, completion_tokens, created_at, updated_at)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                        ON DUPLICATE KEY UPDATE
                            call_count = call_count + VALUES(call_count),
                            prompt_tokens = prompt_tokens + VALUES(prompt_tokens),
                            completion_tokens = completion_tokens + VALUES(completion_tokens),
                            updated_at = VALUES(updated_at)
                        """,
                Ids.newId(), userId, Date.valueOf(statDate), callCount, promptTokens, completionTokens,
                Timestamp.from(now), Timestamp.from(now));
    }

    @Override
    public Optional<UsageDaily> find(String userId, LocalDate statDate) {
        return jdbcTemplate.query(
                        "SELECT * FROM usage_daily WHERE user_id = ? AND stat_date = ?",
                        ROW_MAPPER, userId, Date.valueOf(statDate))
                .stream().findFirst();
    }

    @Override
    public List<UsageDaily> range(String userId, LocalDate from, LocalDate to) {
        return jdbcTemplate.query("""
                        SELECT * FROM usage_daily
                        WHERE user_id = ? AND stat_date BETWEEN ? AND ?
                        ORDER BY stat_date ASC
                        """,
                ROW_MAPPER, userId, Date.valueOf(from), Date.valueOf(to));
    }
}
