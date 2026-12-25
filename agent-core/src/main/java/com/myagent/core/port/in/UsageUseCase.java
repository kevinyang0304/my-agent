package com.myagent.core.port.in;

import java.time.LocalDate;

/**
 * 用量查询用例。
 */
public interface UsageUseCase {

    /**
     * 统计指定用户在时间区间内的调用次数、token 消耗与按日明细。
     * <p><b>注意：</b>from 与 to 都是日粒度闭区间，to 早于 from 属于参数错误，实现应显式抛 INVALID_PARAM 而不是返回空结果；
     * 跨度过大会拉出大量按日明细并拖慢查询，实现方应限制最大跨度。返回值只用于展示，不可作为计费凭证。
     *
     * @param userId 目标用户 ID，必须来自认证上下文而不是前端参数，防止越权查看他人用量
     * @param from   统计起始日期（含），不能为 null
     * @param to     统计结束日期（含），不能为 null 且不得早于 from
     * @return 用量汇总；区间内无数据时各项为 0、daily 为空列表
     */
    UsageSummary summary(String userId, LocalDate from, LocalDate to);
}
