package com.myagent.core.tool.builtin;

import com.myagent.core.tool.spi.AgentTool;
import com.myagent.core.tool.spi.Tool;
import com.myagent.core.tool.spi.ToolContext;
import com.myagent.core.tool.spi.ToolDescriptor;
import com.myagent.core.tool.spi.ToolResult;
import com.myagent.core.tool.spi.ToolRiskLevel;
import com.myagent.domain.model.UsageDaily;
import com.myagent.domain.repository.UsageRepository;

import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 用量查询工具。按 today/week/month 汇总当前用户 token 消耗。
 */
@AgentTool
public class UsageSummaryTool implements Tool {

    private static final ToolDescriptor DESCRIPTOR = new ToolDescriptor(
            "get_usage_summary",
            "查询当前用户的用量统计，包括调用次数与 token 消耗。当用户询问“我今天用了多少”“本周消耗”等用量问题时调用。period 取值 today、week、month，缺省 today。仅能查询当前用户自身数据。",
            Map.of(
                    "type", "object",
                    "properties", Map.of(
                            "period", Map.of("type", "string", "enum", List.of("today", "week", "month"),
                                    "description", "统计周期，缺省 today")),
                    "required", List.of(),
                    "additionalProperties", false),
            ToolRiskLevel.L1,
            2000L,
            true,
            true,
            1);

    private final UsageRepository usageRepository;
    private final Clock clock;

    /**
     * 注入用量仓储与时钟，让统计口径与结算侧保持一致。
     * <p><b>注意：</b>Clock 必须与 ChatApplicationService、UsageService 使用同一个 Bean，
     * 否则"今天用了多少"在不同入口会给出不同答案，用户会认为数据不准；本工具无状态，可被并发调用。
     *
     * @param usageRepository 用量仓储，按日聚合记录
     * @param clock           统一时钟，用于确定"今天"以及周、月的起点
     */
    public UsageSummaryTool(UsageRepository usageRepository, Clock clock) {
        this.usageRepository = usageRepository;
        this.clock = clock;
    }

    /**
     * 返回固定描述符，把统计周期取值限定为 today、week、month。
     * <p><b>注意：</b>Schema 里用 enum 收口周期，但代码对未知取值仍是回落 today 而不是报错，
     * 两者配合的意图是"既能提示模型又不会因拼错而失败"；若改成严格校验，模型遇到新周期说法时会反复重试。
     *
     * @return 工具描述符常量，风险等级 L1、幂等、超时 2000ms
     */
    @Override
    public ToolDescriptor descriptor() {
        return DESCRIPTOR;
    }

    /**
     * 按 today、week、month 汇总当前用户的调用次数与 token 消耗。
     * <p><b>注意：</b>区间为闭区间且包含今天，但今天的数据是实时累加的，回答里的"合计"会小于最终值；
     * week 以本周一为起点（previousOrSame 保证周一当天也不会回到上周），month 以当月 1 日为起点，
     * 二者都以注入时钟的"今天"为终点；用户维度只能取自 context.userId()，不能从 arguments 取，否则越权读取他人用量。
     *
     * @param context   执行上下文，userId 是统计范围唯一依据
     * @param arguments 已校验的参数，period 缺省 today，非法取值按 today 处理
     * @return 成功时回填周期起止、调用次数与输入/输出 token
     */
    @Override
    public ToolResult execute(ToolContext context, Map<String, Object> arguments) {
        String period = arguments.get("period") instanceof String value ? value : "today";
        LocalDate today = LocalDate.now(clock);
        LocalDate from = switch (period) {
            case "week" -> today.with(TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY));
            case "month" -> today.withDayOfMonth(1);
            default -> today;
        };

        List<UsageDaily> daily = usageRepository.range(context.userId(), from, today);
        int callCount = daily.stream().mapToInt(UsageDaily::callCount).sum();
        long promptTokens = daily.stream().mapToLong(UsageDaily::promptTokens).sum();
        long completionTokens = daily.stream().mapToLong(UsageDaily::completionTokens).sum();

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("period", period);
        payload.put("from", from.toString());
        payload.put("to", today.toString());
        payload.put("callCount", callCount);
        payload.put("promptTokens", promptTokens);
        payload.put("completionTokens", completionTokens);

        String display = "统计周期：" + from + " 至 " + today
                + "；调用次数：" + callCount
                + "；输入 token：" + promptTokens
                + "；输出 token：" + completionTokens
                + "；合计 token：" + (promptTokens + completionTokens);
        return ToolResult.ok(payload, display);
    }
}
