package com.myagent.core.port.in;

import java.time.Instant;

/**
 * 登录结果。admin 标记用于前端决定是否展示工具治理入口。
 */
public record LoginResult(
        String token,
        Instant expiresAt,
        String userId,
        String nickname,
        boolean admin) {
}
