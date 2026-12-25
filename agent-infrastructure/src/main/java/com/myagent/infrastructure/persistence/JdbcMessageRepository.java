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

    /**
     * 注入共享的 JdbcTemplate，作为 MessageRepository 端口的 JDBC 适配器。
     * <p><b>注意：</b>连接与事务由 JdbcTemplate 和事务管理器持有，这里不做连接管理；
     * 批量写消息时如果逐条调用 insert，会退化成 N 次往返，需要批量能力应新增批量方法而不是在循环里堆调用。
     *
     * @param jdbcTemplate Spring 管理的 JDBC 模板，内部复用连接池
     */
    public JdbcMessageRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * 写入一条消息，把角色枚举与布尔压缩标记转换成数据库可接受的类型。
     * <p><b>注意：</b>MySQL 没有原生 boolean，compressed 以 0/1 落库，读取侧再用 getBoolean 还原，
     * 两边必须成对维护；token_count 由调用方估算后传入，仓储不回算，估算口径变化会导致历史数据不可比；
     * 消息与所属会话的外键若未建立，conversationId 不存在时这里不会报错，只会留下孤儿行。
     *
     * @param message 待写入的消息，角色 name() 需与列取值兼容
     */
    @Override
    public void insert(Message message) {
        jdbcTemplate.update("""
                        INSERT INTO message (id, conversation_id, role, content, token_count, compressed, created_at)
                        VALUES (?, ?, ?, ?, ?, ?, ?)
                        """,
                message.id(), message.conversationId(), message.role().name(), message.content(),
                message.tokenCount(), message.compressed() ? 1 : 0, Timestamp.from(message.createdAt()));
    }

    /**
     * 按会话正序分页读取历史消息，供导出与全量浏览使用。
     * <p><b>注意：</b>只按 conversation_id 过滤，SQL 里没有 user_id 约束，调用前必须自行确认会话归属；
     * 正序 + OFFSET 深翻页会随页码线性变慢，同一毫秒的多条消息靠 id 兜底排序才稳定；
     * 组装模型上下文不要用它，应走 recentByConversation，否则会把整个会话读进内存。
     *
     * @param conversationId 会话 ID，参数绑定传入
     * @param limit          本页最大条数
     * @param offset         需要跳过的条数
     * @return 按 createdAt 升序排列的消息列表，无数据时为空列表
     */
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

    /**
     * 统计会话内消息条数，用于分页总数回填。
     * <p><b>注意：</b>queryForObject 的返回值统一兜底成 0，避免 null 拆箱 NPE；
     * 该统计依赖 conversation_id 上的索引，长会话频繁调用会产生可观的扫描开销，不要在每轮对话里调。
     *
     * @param conversationId 会话 ID
     * @return 消息总数，无数据时为 0
     */
    @Override
    public long countByConversation(String conversationId) {
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM message WHERE conversation_id = ?", Long.class, conversationId);
        return count == null ? 0L : count;
    }

    /**
     * 取会话最近 N 条消息并以时间正序返回，直接作为模型上下文窗口的历史部分。
     * <p><b>注意：</b>内层先按倒序取 LIMIT 再套一层派生表升序，这样既保证取到"最近"的几条，
     * 又能让返回顺序可直接拼进 prompt，外层若再排序会破坏该语义；
     * SQL 模板里的 LIMIT ? 同样是参数绑定，禁止把 limit 拼进文本；limit 过大时上下文体量会突破模型窗口，
     * 该风险必须由上层按 token 预算再截断。
     *
     * @param conversationId 会话 ID
     * @param limit          取最近多少条，由上层根据窗口大小决定
     * @return 按 createdAt 升序排列的最近消息，无数据时为空列表
     */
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

    /**
     * 在用户可访问范围内按关键字模糊匹配消息内容。
     * <p><b>注意：</b>关键字以 "%" 包裹后作为绑定参数传入，SQL 文本始终是常量模板，不存在注入风险，
     * 但 LIKE 的通配符 % 与 _ 未做转义——用户输入 "%" 会退化为全量匹配，输入 "_" 会变成任意单字符，
     * 需要精确匹配语义时必须先转义这两个字符；JOIN 会话表限定 user_id 是防越权的关键，去掉即等于跨用户检索；
     * role 白名单把 SYSTEM 提示词与 TOOL 结果排除在外，避免内部指令被搜出来。
     *
     * @param userId  当前用户 ID，用于收敛可搜索范围
     * @param keyword 搜索关键字原文，是否区分大小写取决于列的排序规则
     * @param limit   最多返回条数，作为绑定参数传入
     * @return 命中的消息列表，按 createdAt 倒序，无命中时为空列表
     */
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

    /**
     * 把可为空的 DATETIME 列读取成 Instant，供 RowMapper 复用。
     * <p><b>注意：</b>DATETIME(3) 不含时区信息，getTimestamp 依赖 JVM 默认时区解释，跨时区部署会出现整体偏移；
     * 列值为 NULL 时返回 null 而非 Instant.EPOCH，映射到领域对象后需要业务侧容忍空值。
     *
     * @param rs     JDBC 结果集，游标已定位到当前行
     * @param column 时间列名，需与 SELECT 结果列名一致
     * @return 对应时刻；列值为 NULL 时返回 null
     * @throws SQLException 列不存在或结果集已关闭时由驱动抛出，最终由 JdbcTemplate 转换为数据访问异常
     */
    private static Instant toInstant(ResultSet rs, String column) throws SQLException {
        Timestamp timestamp = rs.getTimestamp(column);
        return timestamp == null ? null : timestamp.toInstant();
    }
}
