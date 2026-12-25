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

    /**
     * 注入共享的 JdbcTemplate，作为 PromptTemplateRepository 端口的只读适配器。
     * <p><b>注意：</b>本实现只提供查询能力，模板内容的版本发布依赖数据库迁移脚本，代码里不承担写入职责；
     * 因此模板变更是"发布级"操作，不要在业务代码里绕过仓储直连数据库改模板。
     *
     * @param jdbcTemplate Spring 管理的 JDBC 模板，内部复用连接池
     */
    public JdbcPromptTemplateRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * 读取指定编码下处于启用状态且版本号最高的模板。
     * <p><b>注意：</b>启用标记以 {@code enabled = 1} 的整型条件表达，因为 MySQL 没有真正的 boolean 类型，
     * 写成 {@code enabled = TRUE} 依赖隐式转换容易出错；ORDER BY version DESC + LIMIT 1 取最新版本，
     * 同一编码存在多个启用版本属于数据问题，这里不会报错只会静默取版本号最大的那条；
     * 返回空结果表示该编码没有可用模板，必须由上层兜底默认提示词，不能让 prompt 变成空串。
     *
     * @param code 模板编码，作为绑定参数传入
     * @return 命中时返回版本号最高的启用模板，否则返回空的 Optional
     */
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
