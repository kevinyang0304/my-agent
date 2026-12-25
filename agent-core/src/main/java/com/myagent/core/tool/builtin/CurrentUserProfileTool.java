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

    /**
     * 注入用户与用量仓储及时钟，使工具自身无状态、可被并发调用。
     * <p><b>注意：</b>Clock 必须与用量结算侧是同一个 Bean，否则这里查的"今天"与写入的统计日会错开，
     * 出现"今日已用 0"的假象；工具 Bean 由容器单例持有，禁止在字段里缓存任何用户数据。
     *
     * @param userRepository  用户仓储，用于按上下文中的用户 ID 取账号
     * @param usageRepository 用量仓储，用于读取当日已用 token
     * @param clock           统一时钟，用于确定"今天"
     */
    public CurrentUserProfileTool(UserRepository userRepository, UsageRepository usageRepository, Clock clock) {
        this.userRepository = userRepository;
        this.usageRepository = usageRepository;
        this.clock = clock;
    }

    /**
     * 返回固定描述符，声明为 L1 级只读工具（私有数据、无副作用）。
     * <p><b>注意：</b>必须保持 L1 而不是 L0，因为返回的是个人数据而非公开信息，等级写错会让审计与策略判断失真；
     * description 明确限定"不要用于查询其他用户"，这是给模型的第一道约束，真正的隔离仍靠执行时只用 context.userId()。
     *
     * @return 工具描述符常量，风险等级 L1、幂等、超时 2000ms
     */
    @Override
    public ToolDescriptor descriptor() {
        return DESCRIPTOR;
    }

    /**
     * 读取当前登录用户的账号概要并附上今日用量与剩余额度。
     * <p><b>注意：</b>查询主体只能来自 context.userId()，绝不允许从 arguments 里取用户 ID，否则就是任意用户信息读取；
     * 用户不存在或已禁用时返回 PERMISSION_DENIED 而不是空结果，避免模型把"查不到"编造成"你没有账号"；
     * 剩余额度用 max(0, …) 兜底，配额被下调后历史用量可能超过配额，直接相减会给出负数的荒谬回答。
     *
     * @param context   执行上下文，唯一可信的身份来源
     * @param arguments 已校验的参数，本工具不使用任何入参
     * @return 成功时回填昵称、状态、配额与用量；用户缺失或被禁用时返回权限错误
     */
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
