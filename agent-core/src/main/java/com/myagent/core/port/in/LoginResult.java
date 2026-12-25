package com.myagent.core.port.in;

import java.time.Instant;

/**
 * 登录结果。admin 标记用于前端决定是否展示工具治理入口。
 * <p><b>注意：</b>admin 只服务于界面展示，每个管理接口仍必须在服务端独立鉴权，
 * 前端依据该字段做的隐藏没有任何安全意义；token 是 bearer 凭证，返回给浏览器后须放在防 XSS 的存储位置。
 *
 * @param token     访问令牌，后续请求放在 Authorization 头中，不能出现在 URL 与日志里
 * @param expiresAt 令牌过期时间，与令牌内部声明一致
 * @param userId    用户 ID
 * @param nickname  昵称，用于界面展示，可能为 null
 * @param admin     是否为管理员，仅供前端控制入口显隐
 */
public record LoginResult(
        String token,
        Instant expiresAt,
        String userId,
        String nickname,
        boolean admin) {
}
