package com.myagent.core.port.in;

import com.myagent.domain.model.UsageDaily;

import java.util.List;

/**
 * 用量汇总。daily 为按日明细，便于前端画趋势。
 */
public record UsageSummary(
        int callCount,
        long promptTokens,
        long completionTokens,
        List<UsageDaily> daily) {

    public long totalTokens() {
        return promptTokens + completionTokens;
    }
}
