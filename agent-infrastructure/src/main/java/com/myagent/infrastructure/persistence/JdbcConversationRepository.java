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

    /**
     * 注入共享的 JdbcTemplate，作为 ConversationRepository 端口的 JDBC 适配器。
     * <p><b>注意：</b>连接获取、事务绑定与提交全部交给 Spring 的 JdbcTemplate 与事务管理器，
     * 这里不能自己开连接或手动 commit，否则会脱离上层 @Transactional 的边界，产生半提交数据。
     *
     * @param jdbcTemplate Spring 管理的 JDBC 模板，内部复用连接池
     */
    public JdbcConversationRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * 按主键读取会话，对应端口的可信上下文查询入口。
     * <p><b>注意：</b>SQL 用 {@code SELECT *} 配合列名映射，表结构改名会直接在下标取值时炸掉，
     * 加字段则无感；该语句不含 user_id 条件，处理用户请求时调用即构成越权读取。
     *
     * @param id 会话 ID，作为参数绑定传入而非拼接
     * @return 命中时返回会话，否则返回空的 Optional
     */
    @Override
    public Optional<Conversation> findById(String id) {
        return jdbcTemplate.query("SELECT * FROM conversation WHERE id = ?", ROW_MAPPER, id)
                .stream().findFirst();
    }

    /**
     * 在归属约束下读取会话，把越权判断下推到数据库而不是在内存里过滤。
     * <p><b>注意：</b>对"不存在"和"不属于当前用户"返回同一个空结果，调用方不要在此基础上区分，
     * 否则会形成探测他人会话是否存在的侧信道；这两个条件应命中 (id) 主键后再校验 user_id，代价可控。
     *
     * @param id     会话 ID
     * @param userId 当前登录用户 ID，与 id 同时作为绑定参数
     * @return 命中且归属匹配时返回会话，否则返回空的 Optional
     */
    @Override
    public Optional<Conversation> findByIdAndUserId(String id, String userId) {
        return jdbcTemplate.query(
                        "SELECT * FROM conversation WHERE id = ? AND user_id = ?", ROW_MAPPER, id, userId)
                .stream().findFirst();
    }

    /**
     * 按用户分页列出会话，用 updatedAt 倒序让最近活跃的排在最前。
     * <p><b>注意：</b>LIMIT/OFFSET 均以 ? 绑定，禁止把分页参数拼进 SQL；OFFSET 越大扫描行数越多，
     * 深翻页场景应改成按 updated_at 游标翻页；ORDER BY 追加 id DESC 是为了同一毫秒内写入时排序稳定，
     * 否则翻页会出现重复或漏项，该排序需要 (user_id, updated_at) 上的复合索引支撑。
     *
     * @param userId 当前用户 ID，必填的过滤条件
     * @param limit  本页最大条数，由上层校验后传入
     * @param offset 需要跳过的条数
     * @return 当前页会话列表，无数据时为空列表
     */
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

    /**
     * 统计用户会话总数，供分页结果回填总条数。
     * <p><b>注意：</b>queryForObject 在结果集异常时理论上可能返回 null，这里统一兜底成 0，
     * 避免把 null 拆箱成 NPE；总数与当页内容来自两条 SQL，中间有新写入时总数会与列表不一致，
     * 这种偏差对分页展示可接受，但不要用它做配额或对账。
     *
     * @param userId 当前用户 ID
     * @return 该用户的会话总数，无数据时为 0
     */
    @Override
    public long countByUser(String userId) {
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM conversation WHERE user_id = ?", Long.class, userId);
        return count == null ? 0L : count;
    }

    /**
     * 插入一条完整会话记录，主键与时间戳全部来自领域对象。
     * <p><b>注意：</b>状态以枚举 name() 的字符串形式落库，列定义的长度必须覆盖枚举全量取值，否则写入会被截断报错；
     * Timestamp.from(Instant) 会按 JVM 默认时区换算成无时区的 DATETIME(3)，JVM 与数据库时区不一致时
     * 时间会整体偏移；主键重复会直接抛 DuplicateKeyException，本方法不做幂等处理。
     *
     * @param conversation 待插入的会话，createdAt/updatedAt/status 不能为 null
     */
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

    /**
     * 只推进 updatedAt，用最小写入代价标记会话有新活动。
     * <p><b>注意：</b>仅以 id 为条件、不含 user_id，鉴权必须由调用方在此之前完成；
     * 影响行数为 0 时不会报错，因此它无法用来确认会话是否存在，也不要指望它触发乐观锁。
     *
     * @param id        会话 ID
     * @param updatedAt 新的更新时间，由调用方传入而非取数据库当前时间
     */
    @Override
    public void touch(String id, Instant updatedAt) {
        jdbcTemplate.update("UPDATE conversation SET updated_at = ? WHERE id = ?", Timestamp.from(updatedAt), id);
    }

    /**
     * 修改会话标题并同步推进更新时间。
     * <p><b>注意：</b>标题长度与空白校验由应用服务负责，仓储不做清洗，超长值会被数据库拒绝或按
     * sql_mode 静默截断；同样只以 id 为条件，越权拦截依赖调用方先做归属查询。
     *
     * @param id        会话 ID
     * @param title     新标题，按参数绑定传入，不做字符串拼接
     * @param updatedAt 新的更新时间
     */
    @Override
    public void rename(String id, String title, Instant updatedAt) {
        jdbcTemplate.update("UPDATE conversation SET title = ?, updated_at = ? WHERE id = ?",
                title, Timestamp.from(updatedAt), id);
    }

    /**
     * 切换会话状态，用于归档/恢复这类不删除数据的操作。
     * <p><b>注意：</b>状态以枚举 name() 写入，新增枚举值时旧数据库行不会自动迁移，读取侧 valueOf 会抛
     * IllegalArgumentException；本方法不校验状态迁移是否合法，同一目标状态重复写入是幂等的。
     *
     * @param id        会话 ID
     * @param status    目标状态枚举，其 name() 必须与列中已有取值集合兼容
     * @param updatedAt 新的更新时间
     */
    @Override
    public void updateStatus(String id, ConversationStatus status, Instant updatedAt) {
        jdbcTemplate.update("UPDATE conversation SET status = ?, updated_at = ? WHERE id = ?",
                status.name(), Timestamp.from(updatedAt), id);
    }

    /**
     * 把可为空的 DATETIME 列读取成 Instant，供 RowMapper 复用。
     * <p><b>注意：</b>DATETIME(3) 本身不带时区，getTimestamp 按 JVM 默认时区解释，JVM 与数据库时区不一致时
     * 读出的时间会整体偏移，这是"落库时间和查询时间差 8 小时"最常见的根因；
     * 列值为 NULL 时返回 null 而不是 Instant.EPOCH，映射到领域对象后可能触发业务侧空指针。
     *
     * @param rs     JDBC 结果集，游标已定位到当前行
     * @param column 时间列名，需与 SELECT 结果中的列名一致
     * @return 对应时刻；列值为 NULL 时返回 null
     * @throws SQLException 列不存在或结果集已关闭时由 JDBC 驱动抛出，会继续上抛给调用方的查询异常处理
     */
    private static Instant toInstant(ResultSet rs, String column) throws SQLException {
        Timestamp timestamp = rs.getTimestamp(column);
        return timestamp == null ? null : timestamp.toInstant();
    }
}
