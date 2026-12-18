package com.myagent.core.tool.builtin;

import com.myagent.core.tool.spi.AgentTool;
import com.myagent.core.tool.spi.Tool;
import com.myagent.core.tool.spi.ToolContext;
import com.myagent.core.tool.spi.ToolDescriptor;
import com.myagent.core.tool.spi.ToolErrorCode;
import com.myagent.core.tool.spi.ToolResult;
import com.myagent.core.tool.spi.ToolRiskLevel;
import com.myagent.domain.enums.UserStatus;
import com.myagent.domain.model.UsageDaily;
import com.myagent.domain.model.UserAccount;
import com.myagent.domain.repository.UsageRepository;
import com.myagent.domain.repository.UserRepository;

import java.time.Clock;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 当前用户画像工具。仅返回当前登录用户的脱敏概要，杜绝越权查询他人信息。
 */
@AgentTool
public class CurrentUserProfileTool implements Tool {

    private static final ToolDescriptor DESCRIPTOR = new ToolDescriptor(
            "get_current_user_profile",
            "查询当前登录用户的账号概要，包括昵称、账号状态、每日 token 配额与今日已用量。仅当用户询问“我的额度”“我的用量”“我的账号状态”时调用，不要用于查询其他用户。无需参数。",
            Map.of(
                    "type", "object",
                    "properties", Map.of(),
                    "required", List.of(),
                    "additionalProperties", false),
            ToolRiskLevel.L1,
            2000L,
            true,
            true,
            1);

    private final UserRepository userRepository;
    private final UsageRepository usageRepository;
    private final Clock clock;

    public CurrentUserProfileTool(UserRepository userRepository, UsageRepository usageRepository, Clock clock) {
        this.userRepository = userRepository;
        this.usageRepository = usageRepository;
        this.clock = clock;
    }

    @Override
    public ToolDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public ToolResult execute(ToolContext context, Map<String, Object> arguments) {
        Optional<UserAccount> userOptional = userRepository.findById(context.userId());
        if (userOptional.isEmpty()) {
            return ToolResult.fail(ToolErrorCode.PERMISSION_DENIED, "无法获取当前用户信息");
        }
        UserAccount user = userOptional.get();
        if (user.status() == UserStatus.DISABLED) {
            return ToolResult.fail(ToolErrorCode.PERMISSION_DENIED, "当前账号已被禁用");
        }

        LocalDate today = LocalDate.now(clock);
        UsageDaily usage = usageRepository.find(user.id(), today)
                .orElse(new UsageDaily(user.id(), today, 0, 0L, 0L));
        long usedTokens = usage.totalTokens();
        long remaining = Math.max(0L, user.dailyTokenQuota() - usedTokens);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("nickname", user.nickname());
        payload.put("status", user.status().name());
        payload.put("dailyTokenQuota", user.dailyTokenQuota());
        payload.put("todayUsedTokens", usedTokens);
        payload.put("remainingTokens", remaining);

        String display = "当前用户：" + user.nickname()
                + "；账号状态：" + user.status().name()
                + "；每日 token 配额：" + user.dailyTokenQuota()
                + "；今日已用：" + usedTokens
                + "；剩余可用：" + remaining;
        return ToolResult.ok(payload, display);
    }
}
