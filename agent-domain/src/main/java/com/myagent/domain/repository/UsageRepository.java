package com.myagent.domain.repository;

import com.myagent.domain.model.UsageDaily;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * 用量仓储。increment 必须实现为原子自增 upsert，避免并发丢数。
 */
public interface UsageRepository {

    /**
     * 按 (userId, statDate) 原子累加当日用量，记录不存在时自动新建。
     * <p><b>注意：</b>并发安全完全依赖数据库的 upsert 语义，禁止在应用层"先查再写"，否则并发下会丢计数；
     * 即使三个增量都是 0 也会产生（或刷新）一条记录，不想建行就不要调用。
     *
     * @param userId           用户 ID
     * @param statDate         统计日期，按自然日聚合
     * @param callCount        本次新增的调用次数，可为 0
     * @param promptTokens     本次新增的输入 token 数
     * @param completionTokens 本次新增的输出 token 数
     * @param now              写入时间，由调用方统一取时钟以保证同一请求内时间一致
     */
    void increment(String userId, LocalDate statDate, int callCount, long promptTokens, long completionTokens, Instant now);

    /**
     * 查询某用户某一天的用量汇总。
     * <p><b>注意：</b>当天没有任何调用时返回的是 Optional.empty() 而不是一条全 0 记录，
     * 做配额判断的调用方要把 empty 当作 0 处理，不要误判成"用量未知"而跳过限制。
     *
     * @param userId   用户 ID
     * @param statDate 统计日期
     * @return 当天的用量；无记录时返回 Optional.empty()
     */
    Optional<UsageDaily> find(String userId, LocalDate statDate);

    /**
     * 查询闭区间 [from, to] 内的每日用量，用于报表趋势。
     * <p><b>注意：</b>没有调用的日期不会补 0，返回值是稀疏的，画图前必须自行按日补齐；
     * from 晚于 to 时不会报错，只会得到空列表，参数顺序需要调用方自己保证。
     *
     * @param userId 用户 ID
     * @param from   起始日期，包含
     * @param to     结束日期，包含
     * @return 按 statDate 升序的用量列表，无数据时为空列表
     */
    List<UsageDaily> range(String userId, LocalDate from, LocalDate to);
}
