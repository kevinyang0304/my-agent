package com.myagent.core.port.out;

import java.time.Instant;

/**
 * 签发结果。
 * <p><b>注意：</b>token 一经签发即生效，无状态实现无法在有效期内单独吊销，只有更换 tokenSecret 才能让它全量失效；
 * expiresAt 必须与令牌内部声明的过期时间严格一致，否则前端会提前下线或带着已失效令牌请求。
 *
 * @param token     签发出的访问令牌原文，属于敏感凭证，禁止写日志
 * @param expiresAt 令牌过期时间
 */
public record IssuedToken(String token, Instant expiresAt) {
}
