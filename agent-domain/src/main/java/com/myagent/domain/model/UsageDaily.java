package com.myagent.domain.model;

import java.time.LocalDate;

/**
 * 用户按日用量。唯一键 (user_id, stat_date)，写入采用自增 upsert。
 */
public record UsageDaily(
        String userId,
        LocalDate statDate,
        int callCount,
        long promptTokens,
        long completionTokens) {

    /**
     * 汇总当日的输入与输出 token，作为配额判断与报表的展示口径。
     * <p><b>注意：</b>用 long 而不是 int，是因为单日累计在多用户高频调用下会超过 int 上限；
     * 调用方不要先把它转成 int 再参与比较，否则配额判断会因溢出而失效。
     *
     * @return promptTokens 与 completionTokens 之和，非负
     */
    public long totalTokens() {
        return promptTokens + completionTokens;
    }
}
