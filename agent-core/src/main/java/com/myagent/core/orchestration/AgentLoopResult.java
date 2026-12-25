package com.myagent.core.orchestration;

import com.myagent.domain.value.TokenUsage;

/**
 * 一次 Agent 循环的终态。toolInvocations 用于计费与审计统计。
 * <p><b>注意：</b>只有正常返回才会产生该对象，循环中途抛异常时这些统计会缺失，
 * 用量对账不能只依赖它，必须结合上游账单；steps 是实际执行步数，可用于观察是否频繁撞到 maxSteps 上限。
 *
 * @param answer         最终回给用户的文本，可能来自模型也可能来自步数耗尽时的兜底话术
 * @param usage          本轮累计 token 用量，为估算/上游汇总值，不可直接作为计费唯一依据
 * @param toolInvocations 实际执行的工具次数（不含被跳过的重复调用），用于审计与配额统计
 * @param steps          实际消耗的推理步数，最大值受 AgentProperties.maxSteps 限制
 */
public record AgentLoopResult(
        String answer,
        TokenUsage usage,
        int toolInvocations,
        int steps) {
}
