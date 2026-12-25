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

    /**
     * 注入共享的 JdbcTemplate，作为用量统计的读写适配器。
     * <p><b>注意：</b>用量写入发生在每轮对话结束路径上，属于热路径；它和业务数据共用连接池，
     * 一旦这里变慢会直接拉长对话耗时，因此任何改动都要评估对单次调用的往返次数影响。
     *
     * @param jdbcTemplate Spring 管理的 JDBC 模板，内部复用连接池
     */
    public JdbcUsageRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * 以原子 upsert 累加某用户某天的调用次数与 token 用量。
     * <p><b>注意：</b>累加依赖表上的唯一键 (user_id, stat_date)，唯一键变更会让写法失效并插出重复行；
     * {@code VALUES(列)} 在 MySQL 8.0.20 起已被标记弃用并持续告警，后续版本会移除，
     * 迁移时应改用行别名语法（{@code INSERT ... AS new} 后引用 {@code new.列}）；
     * 自增列 id 每次请求都会生成新值，冲突分支不会更新它；金额式的计数必须保持"只加不写死"，
     * 否则并发下会互相覆盖导致丢计数。
     *
     * @param userId           用户 ID，与 statDate 共同构成唯一键
     * @param statDate         统计日期，按天聚合的维度
     * @param callCount        本次要累加的调用次数，通常为 1
     * @param promptTokens     本次要累加的输入 token 数
     * @param completionTokens 本次要累加的输出 token 数
     * @param now              本次写入时间，同时写入 created_at 与 updated_at
     */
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

    /**
     * 读取某用户某一天的用量快照，用于当日配额的实时判断。
     * <p><b>注意：</b>查询结果只反映已落库的数据，同一用户并发请求在"检查"与"累加"之间并不互斥，
     * 因此配额是软限制，理论上允许最后几个并发请求略微超限，这是用性能换来的取舍；
     * 日期以 LocalDate 传入并按 DATE 列比较，与 updated_at 的时区处理方式不同，注意别混用。
     *
     * @param userId   用户 ID
     * @param statDate 统计日期
     * @return 命中时返回当日用量，否则返回空的 Optional（表示当天还没有调用记录）
     */
    @Override
    public Optional<UsageDaily> find(String userId, LocalDate statDate) {
        return jdbcTemplate.query(
                        "SELECT * FROM usage_daily WHERE user_id = ? AND stat_date = ?",
                        ROW_MAPPER, userId, Date.valueOf(statDate))
                .stream().findFirst();
    }

    /**
     * 按日期区间读取用量明细，供报表与趋势展示。
     * <p><b>注意：</b>BETWEEN 是闭区间，from 与 to 两端都会被包含，统计"过去 7 天"时要自己确认边界；
     * 区间没有长度上限，跨度过大时会把整段明细一次性读进内存，调用方应限制跨度；
     * 结果按 stat_date 升序返回，可直接用于绘图，不要在前端再排序一次。
     *
     * @param userId 用户 ID
     * @param from   起始日期，包含该天
     * @param to     结束日期，包含该天；早于 from 时返回空列表
     * @return 按日期升序排列的用量列表，无数据时为空列表
     */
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
