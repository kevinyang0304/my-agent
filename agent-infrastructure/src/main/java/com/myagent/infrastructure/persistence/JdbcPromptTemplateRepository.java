package com.myagent.infrastructure.persistence;

import com.myagent.domain.model.PromptTemplate;
import com.myagent.domain.repository.PromptTemplateRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.Optional;

/**
 * 提示词模板仓储实现。只返回启用状态下的最高版本。
 */
@Repository
public class JdbcPromptTemplateRepository implements PromptTemplateRepository {

    private static final RowMapper<PromptTemplate> ROW_MAPPER = (rs, rowNum) -> new PromptTemplate(
            rs.getString("id"),
            rs.getString("code"),
            rs.getInt("version"),
            rs.getString("content"),
            rs.getBoolean("enabled"),
            rs.getTimestamp("created_at") == null ? null : rs.getTimestamp("created_at").toInstant());

    private final JdbcTemplate jdbcTemplate;

    public JdbcPromptTemplateRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public Optional<PromptTemplate> findLatestEnabled(String code) {
        return jdbcTemplate.query("""
                        SELECT * FROM prompt_template
                        WHERE code = ? AND enabled = 1
                        ORDER BY version DESC
                        LIMIT 1
                        """,
                ROW_MAPPER, code)
                .stream().findFirst();
    }
}
