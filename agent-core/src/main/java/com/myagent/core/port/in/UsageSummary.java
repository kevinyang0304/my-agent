package com.myagent.core.port.in;

import com.myagent.domain.model.UsageDaily;

import java.util.List;

/**
 * 用量汇总。daily 为按日明细，便于前端画趋势。
 * <p><b>注意：</b>callCount 与 token 数都是上游返回值或本地估算，会因流中断、重试而少记，
 * 只能用于展示与趋势，不能作为计费或配额扣减的依据。
 *
 * @param callCount        区间内的对话调用次数
 * @param promptTokens     输入侧 token 合计，可能为估算值
 * @param completionTokens 输出侧 token 合计，可能为估算值
 * @param daily            按日明细，无数据时为空列表而不是 null
 */
public record UsageSummary(
        int callCount,
        long promptTokens,
        long completionTokens,
        List<UsageDaily> daily) {

    /**
     * 汇总输入与输出两侧的 token 消耗，得到总量供前端展示。
     * <p><b>注意：</b>两个字段口径必须一致（都是上游实测或都是估算），混用会让总量失真；
     * 该数值仅用于展示，不要拿它做余额扣减或对账。
     *
     * @return promptTokens 与 completionTokens 之和
     */
    public long totalTokens() {
        return promptTokens + completionTokens;
    }
}
