package com.myagent.core.port.out;

import java.time.Instant;

/**
 * 令牌签发与校验端口。实现可替换为 JWT 或集中式会话服务。
 */
public interface TokenService {

    /**
     * 为指定用户签发访问令牌。
     * <p><b>注意：</b>实现是无状态的，签发后无法在有效期内单独吊销，只有更换 tokenSecret 才能让全部令牌失效；
     * 有效期取自 SecurityProperties.tokenTtlMinutes，返回的 expiresAt 必须与令牌内部声明严格一致，
     * 否则前端会提前下线或带着已失效令牌继续请求。
     *
     * @param userId 令牌归属用户 ID，不能为 null
     * @return 新签发的令牌与过期时间
     */
    IssuedToken issue(String userId);

    /**
     * 校验令牌并返回用户 ID，非法或过期时抛出 BizException。
     * <p><b>注意：</b>必须同时校验签名与过期时间，签名比较要用恒定时间比较，普通字符串 equals 会泄露时序信息；
     * 校验失败统一抛 UNAUTHORIZED，不要区分「签名错误」与「已过期」，避免为攻击者提供探测线索。
     *
     * @param token 待校验的令牌原文，允许为 null（实现应视为非法）
     * @return 令牌归属的用户 ID，非 null
     * @throws com.myagent.common.BizException 令牌缺失、签名非法或已过期时抛出，错误码 UNAUTHORIZED
     */
    String verify(String token);
}
