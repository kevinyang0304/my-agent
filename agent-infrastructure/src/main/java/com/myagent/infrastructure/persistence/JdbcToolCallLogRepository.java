package com.myagent.infrastructure.persistence;

import com.myagent.domain.model.ToolCallLog;
import com.myagent.domain.repository.ToolCallLogRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;

/**
 * 工具审计仓储实现。由异步记录器调用，单条插入，不参与业务事务。
 */
@Repository
public class JdbcToolCallLogRepository implements ToolCallLogRepository {

    private final JdbcTemplate jdbcTemplate;

    public JdbcToolCallLogRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void insert(ToolCallLog log) {
        jdbcTemplate.update("""
                        INSERT INTO tool_call_log
                            (id, conversation_id, message_id, tool_name, args_digest, result_digest,
                             status, error_code, latency_ms, trace_id, created_at)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """,
                log.id(), log.conversationId(), log.messageId(), log.toolName(),
                log.argsDigest(), log.resultDigest(), log.status().name(), log.errorCode(),
                log.latencyMs(), log.traceId(), Timestamp.from(log.createdAt()));
    }
}
