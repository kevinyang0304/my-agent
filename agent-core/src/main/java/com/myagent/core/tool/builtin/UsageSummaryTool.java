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

    public UsageSummaryTool(UsageRepository usageRepository, Clock clock) {
        this.usageRepository = usageRepository;
        this.clock = clock;
    }

    @Override
    public ToolDescriptor descriptor() {
        return DESCRIPTOR;
    }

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
