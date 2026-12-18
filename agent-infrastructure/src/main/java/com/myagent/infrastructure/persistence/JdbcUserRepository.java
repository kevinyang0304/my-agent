package com.myagent.infrastructure.persistence;

import com.myagent.domain.enums.UserStatus;
import com.myagent.domain.model.UserAccount;
import com.myagent.domain.repository.UserRepository;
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
 * 用户仓储实现。SQL 全部显式书写，便于审计与索引优化。
 */
@Repository
public class JdbcUserRepository implements UserRepository {

    private static final RowMapper<UserAccount> ROW_MAPPER = (rs, rowNum) -> new UserAccount(
            rs.getString("id"),
            rs.getString("username"),
            rs.getString("password_hash"),
            rs.getString("nickname"),
            UserStatus.valueOf(rs.getString("status")),
            rs.getInt("daily_token_quota"),
            toInstant(rs, "created_at"),
            toInstant(rs, "updated_at"));

    private final JdbcTemplate jdbcTemplate;

    public JdbcUserRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public Optional<UserAccount> findById(String id) {
        List<UserAccount> users = jdbcTemplate.query(
                "SELECT * FROM user_account WHERE id = ?", ROW_MAPPER, id);
        return users.stream().findFirst();
    }

    @Override
    public Optional<UserAccount> findByUsername(String username) {
        List<UserAccount> users = jdbcTemplate.query(
                "SELECT * FROM user_account WHERE username = ?", ROW_MAPPER, username);
        return users.stream().findFirst();
    }

    @Override
    public void insert(UserAccount user) {
        jdbcTemplate.update("""
                        INSERT INTO user_account
                            (id, username, password_hash, nickname, status, daily_token_quota, created_at, updated_at)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                        """,
                user.id(), user.username(), user.passwordHash(), user.nickname(),
                user.status().name(), user.dailyTokenQuota(),
                Timestamp.from(user.createdAt()), Timestamp.from(user.updatedAt()));
    }

    private static Instant toInstant(ResultSet rs, String column) throws SQLException {
        Timestamp timestamp = rs.getTimestamp(column);
        return timestamp == null ? null : timestamp.toInstant();
    }
}
