package com.myagent.infrastructure.persistence;

import com.myagent.domain.enums.ConversationStatus;
import com.myagent.domain.model.Conversation;
import com.myagent.domain.repository.ConversationRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * 会话仓储实现。所有按用户查询都强制带 user_id 条件。
 */
@Repository
public class JdbcConversationRepository implements ConversationRepository {

    private static final RowMapper<Conversation> ROW_MAPPER = (rs, rowNum) -> new Conversation(
            rs.getString("id"),
            rs.getString("user_id"),
            rs.getString("title"),
            rs.getString("model_name"),
            ConversationStatus.valueOf(rs.getString("status")),
            toInstant(rs, "created_at"),
            toInstant(rs, "updated_at"));

    private final JdbcTemplate jdbcTemplate;

    public JdbcConversationRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public Optional<Conversation> findById(String id) {
        return jdbcTemplate.query("SELECT * FROM conversation WHERE id = ?", ROW_MAPPER, id)
                .stream().findFirst();
    }

    @Override
    public Optional<Conversation> findByIdAndUserId(String id, String userId) {
        return jdbcTemplate.query(
                        "SELECT * FROM conversation WHERE id = ? AND user_id = ?", ROW_MAPPER, id, userId)
                .stream().findFirst();
    }

    @Override
    public List<Conversation> pageByUser(String userId, int limit, int offset) {
        return jdbcTemplate.query("""
                        SELECT * FROM conversation
                        WHERE user_id = ?
                        ORDER BY updated_at DESC, id DESC
                        LIMIT ? OFFSET ?
                        """,
                ROW_MAPPER, userId, limit, offset);
    }

    @Override
    public long countByUser(String userId) {
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM conversation WHERE user_id = ?", Long.class, userId);
        return count == null ? 0L : count;
    }

    @Override
    public void insert(Conversation conversation) {
        jdbcTemplate.update("""
                        INSERT INTO conversation (id, user_id, title, model_name, status, created_at, updated_at)
                        VALUES (?, ?, ?, ?, ?, ?, ?)
                        """,
                conversation.id(), conversation.userId(), conversation.title(), conversation.modelName(),
                conversation.status().name(),
                Timestamp.from(conversation.createdAt()), Timestamp.from(conversation.updatedAt()));
    }

    @Override
    public void touch(String id, Instant updatedAt) {
        jdbcTemplate.update("UPDATE conversation SET updated_at = ? WHERE id = ?", Timestamp.from(updatedAt), id);
    }

    @Override
    public void rename(String id, String title, Instant updatedAt) {
        jdbcTemplate.update("UPDATE conversation SET title = ?, updated_at = ? WHERE id = ?",
                title, Timestamp.from(updatedAt), id);
    }

    @Override
    public void updateStatus(String id, ConversationStatus status, Instant updatedAt) {
        jdbcTemplate.update("UPDATE conversation SET status = ?, updated_at = ? WHERE id = ?",
                status.name(), Timestamp.from(updatedAt), id);
    }

    private static Instant toInstant(ResultSet rs, String column) throws SQLException {
        Timestamp timestamp = rs.getTimestamp(column);
        return timestamp == null ? null : timestamp.toInstant();
    }
}
