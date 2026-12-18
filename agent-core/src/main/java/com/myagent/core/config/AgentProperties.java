package com.myagent.core.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Agent 编排参数。所有硬约束集中在此，禁止散落在业务代码里。
 */
@ConfigurationProperties(prefix = "app.agent")
public record AgentProperties(
        @DefaultValue("5") int maxSteps,
        @DefaultValue("3") int maxParallelTools,
        @DefaultValue("60000") long totalTimeoutMs,
        @DefaultValue("1500") int toolResultTokenBudget,
        @DefaultValue("20") int historyWindow,
        @DefaultValue("30") int userRequestLimitPerMinute,
        @DefaultValue("200") int maxUserInputChars) {
}
