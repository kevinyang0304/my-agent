package com.myagent.core.orchestration;

import com.myagent.domain.value.TokenUsage;

/**
 * 一次 Agent 循环的终态。toolInvocations 用于计费与审计统计。
 */
public record AgentLoopResult(
        String answer,
        TokenUsage usage,
        int toolInvocations,
        int steps) {
}
