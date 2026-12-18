package com.myagent.infrastructure.persistence;

import com.myagent.domain.enums.MessageRole;
import com.myagent.domain.model.Message;
import com.myagent.domain.repository.MessageRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

/**
 * 消息仓储实现。检索通过 JOIN 会话表强制限定 user_id，杜绝跨用户越权。
 */
@Repository
public class JdbcMessageRepository implements MessageRepository {

    private static final RowMapper<Message> ROW_MAPPER = (rs, rowNum) -> new Message(
            rs.getString("id"),
            rs.getString("conversation_id"),
            MessageRole.valueOf(rs.getString("role")),
            rs.getString("content"),
            rs.getInt("token_count"),
            rs.getBoolean("compressed"),
            toInstant(rs, "created_at"));

    private final JdbcTemplate jdbcTemplate;

    public JdbcMessageRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void insert(Message message) {
        jdbcTemplate.update("""
                        INSERT INTO message (id, conversation_id, role, content, token_count, compressed, created_at)
                        VALUES (?, ?, ?, ?, ?, ?, ?)
                        """,
                message.id(), message.conversationId(), message.role().name(), message.content(),
                message.tokenCount(), message.compressed() ? 1 : 0, Timestamp.from(message.createdAt()));
    }

    @Override
    public List<Message> pageByConversation(String conversationId, int limit, int offset) {
        return jdbcTemplate.query("""
                        SELECT * FROM message
                        WHERE conversation_id = ?
                        ORDER BY created_at ASC, id ASC
                        LIMIT ? OFFSET ?
                        """,
                ROW_MAPPER, conversationId, limit, offset);
    }

    @Override
    public long countByConversation(String conversationId) {
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM message WHERE conversation_id = ?", Long.class, conversationId);
        return count == null ? 0L : count;
    }

    @Override
    public List<Message> recentByConversation(String conversationId, int limit) {
        return jdbcTemplate.query("""
                        SELECT * FROM (
                            SELECT * FROM message
                            WHERE conversation_id = ?
                            ORDER BY created_at DESC, id DESC
                            LIMIT ?
                        ) recent
                        ORDER BY created_at ASC, id ASC
                        """,
                ROW_MAPPER, conversationId, limit);
    }

    @Override
    public List<Message> searchByUser(String userId, String keyword, int limit) {
        String pattern = "%" + keyword + "%";
        return jdbcTemplate.query("""
                        SELECT m.* FROM message m
                        JOIN conversation c ON m.conversation_id = c.id
                        WHERE c.user_id = ?
                          AND m.role IN ('USER', 'ASSISTANT')
                          AND m.content LIKE ?
                        ORDER BY m.created_at DESC, m.id DESC
                        LIMIT ?
                        """,
                ROW_MAPPER, userId, pattern, limit);
    }

    private static Instant toInstant(ResultSet rs, String column) throws SQLException {
        Timestamp timestamp = rs.getTimestamp(column);
        return timestamp == null ? null : timestamp.toInstant();
    }
}
