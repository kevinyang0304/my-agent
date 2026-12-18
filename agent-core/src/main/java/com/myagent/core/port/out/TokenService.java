package com.myagent.core.port.out;

import java.time.Instant;

/**
 * 令牌签发与校验端口。实现可替换为 JWT 或集中式会话服务。
 */
public interface TokenService {

    IssuedToken issue(String userId);

    /**
     * 校验令牌并返回用户 ID，非法或过期时抛出 BizException。
     */
    String verify(String token);
}
