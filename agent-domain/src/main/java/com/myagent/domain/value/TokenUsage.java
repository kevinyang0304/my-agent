package com.myagent.domain.value;

/**
 * token 用量。用于计量、配额与成本统计。
 *
 * @param promptTokens     输入侧消耗的 token 数，非负
 * @param completionTokens 输出侧消耗的 token 数，非负
 */
public record TokenUsage(int promptTokens, int completionTokens) {

    public static final TokenUsage ZERO = new TokenUsage(0, 0);

    /**
     * 汇总本次调用的输入与输出 token，用于单次计费与展示。
     * <p><b>注意：</b>两个 int 直接相加可能溢出，单次调用量级远够用，
     * 但跨请求累计时必须用 plus 得到新对象，而不是把多次 total() 的结果加到一个 int 里。
     *
     * @return promptTokens 与 completionTokens 之和
     */
    public int total() {
        return promptTokens + completionTokens;
    }

    /**
     * 累加另一次调用的用量，供多轮工具调用循环里汇总总消耗。
     * <p><b>注意：</b>other 为 null 时直接返回 this 本身而不是副本，TokenUsage 不可变所以安全；
     * 也正因为 null 被当 0 静默忽略，不能用返回值是否变化来判断"上游到底有没有报用量"。
     *
     * @param other 另一次调用的用量，允许为 null，视为 0
     * @return 相加后的新实例；入参为 null 时返回当前实例
     */
    public TokenUsage plus(TokenUsage other) {
        if (other == null) {
            return this;
        }
        return new TokenUsage(promptTokens + other.promptTokens(), completionTokens + other.completionTokens());
    }
}
