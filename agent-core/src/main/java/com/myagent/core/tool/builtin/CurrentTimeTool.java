package com.myagent.core.tool.builtin;

import com.myagent.core.tool.spi.AgentTool;
import com.myagent.core.tool.spi.Tool;
import com.myagent.core.tool.spi.ToolContext;
import com.myagent.core.tool.spi.ToolDescriptor;
import com.myagent.core.tool.spi.ToolErrorCode;
import com.myagent.core.tool.spi.ToolResult;
import com.myagent.core.tool.spi.ToolRiskLevel;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 时间工具。模型无法感知真实时间，涉及日期的问题必须走该工具，避免编造。
 */
@AgentTool
public class CurrentTimeTool implements Tool {

    private static final ToolDescriptor DESCRIPTOR = new ToolDescriptor(
            "get_current_time",
            "获取当前真实时间。当用户询问今天日期、现在几点、星期几，或任何需要以当前时间为基准的计算时，必须先调用本工具，禁止凭记忆回答。可指定时区，默认使用 Asia/Shanghai。无需业务参数。",
            Map.of(
                    "type", "object",
                    "properties", Map.of(
                            "timezone", Map.of("type", "string", "maxLength", 64,
                                    "description", "IANA 时区，例如 Asia/Shanghai，缺省为 Asia/Shanghai"),
                            "format", Map.of("type", "string", "enum", List.of("iso", "datetime", "date"),
                                    "description", "返回格式，缺省为 datetime")),
                    "required", List.of(),
                    "additionalProperties", false),
            ToolRiskLevel.L0,
            1000L,
            true,
            true,
            1);

    @Override
    public ToolDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public ToolResult execute(ToolContext context, Map<String, Object> arguments) {
        String timezone = arguments.get("timezone") instanceof String tz ? tz : "Asia/Shanghai";
        String format = arguments.get("format") instanceof String f ? f : "datetime";

        java.time.ZoneId zone;
        try {
            zone = java.time.ZoneId.of(timezone);
        } catch (RuntimeException e) {
            return ToolResult.fail(ToolErrorCode.PARAM_INVALID, "无效的时区: " + timezone);
        }

        java.time.ZonedDateTime now = java.time.ZonedDateTime.now(zone);
        String display = switch (format) {
            case "iso" -> now.toOffsetDateTime().toString();
            case "date" -> now.toLocalDate().toString();
            default -> now.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
        };

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("iso", now.toOffsetDateTime().toString());
        payload.put("date", now.toLocalDate().toString());
        payload.put("time", now.toLocalTime().withNano(0).toString());
        payload.put("weekday", now.getDayOfWeek().getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.CHINA));
        payload.put("timezone", zone.getId());

        String weekday = now.getDayOfWeek().getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.CHINA);
        return ToolResult.ok(payload, "当前时间：" + display + "（" + now.toLocalDate() + " " + weekday + "，时区 " + zone.getId() + "）");
    }
}
