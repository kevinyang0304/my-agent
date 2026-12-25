package com.myagent.core.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Agent 编排参数。所有硬约束集中在此，禁止散落在业务代码里。
 * <p><b>注意：</b>这里是全局默认值，调大 maxSteps、historyWindow 会直接放大单次对话的 token 消耗与尾延迟；
 * 需要按会话差异化时只能走会话级覆盖字段，不要在业务代码里对这些常量做特判，否则硬约束会失去单一事实来源。
 *
 * @param maxSteps                  单轮对话内「模型推理 → 工具执行」的最大往返步数，默认 5，用尽后返回兜底话术
 * @param maxParallelTools          单步允许下发的工具调用数上限，超出的调用会被直接截断丢弃，模型可能误以为已执行
 * @param totalTimeoutMs            单次对话的总耗时预算（毫秒），默认 60000，这是整轮预算而非单次模型请求的超时
 * @param toolResultTokenBudget     单个工具结果回填给模型的 token 预算估算值，只用于截断控制，不能作为计费依据
 * @param historyWindow             回填给模型的历史消息条数窗口，越大越贵，还会挤占工具结果与系统提示词的空间
 * @param userRequestLimitPerMinute 单用户每分钟允许的请求次数，限流按该值做窗口计数，超限返回 RATE_LIMITED
 * @param maxUserInputChars         单条用户输入允许的最大长度，按 UTF-16 char 计数，emoji 等增补字符占 2 个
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
