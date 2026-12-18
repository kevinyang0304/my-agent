package com.myagent.infrastructure.security;

import com.myagent.common.BizException;
import com.myagent.core.config.SecurityProperties;
import com.myagent.core.port.out.IssuedToken;
import com.myagent.core.port.out.TokenService;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;

/**
 * 轻量 HMAC 令牌实现。格式：base64url(payload).base64url(hmac)，payload 为 userId|过期秒。
 * 无第三方依赖，签名比较使用常量时间算法防止时序攻击。
 */
@Component
public class HmacTokenService implements TokenService {

    private static final String ALGORITHM = "HmacSHA256";
    private static final int MIN_SECRET_LENGTH = 16;

    private final SecurityProperties properties;
    private final Clock clock;
    private final SecretKeySpec secretKey;
    private final Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();
    private final Base64.Decoder decoder = Base64.getUrlDecoder();

    public HmacTokenService(SecurityProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
        String secret = properties.tokenSecret();
        if (secret == null || secret.length() < MIN_SECRET_LENGTH) {
            throw new IllegalStateException("app.security.token-secret 长度不能少于 " + MIN_SECRET_LENGTH + " 个字符");
        }
        this.secretKey = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), ALGORITHM);
    }

    @Override
    public IssuedToken issue(String userId) {
        Instant expiresAt = clock.instant().plusSeconds(properties.tokenTtlMinutes() * 60);
        String payload = userId + "|" + expiresAt.getEpochSecond();
        String encodedPayload = encoder.encodeToString(payload.getBytes(StandardCharsets.UTF_8));
        String signature = encoder.encodeToString(sign(payload));
        return new IssuedToken(encodedPayload + "." + signature, expiresAt);
    }

    @Override
    public String verify(String token) {
        if (token == null || token.isBlank()) {
            throw BizException.unauthorized("缺少访问令牌");
        }
        String[] parts = token.split("\\.");
        if (parts.length != 2) {
            throw BizException.unauthorized("令牌格式非法");
        }

        String payload;
        byte[] actualSignature;
        try {
            payload = new String(decoder.decode(parts[0]), StandardCharsets.UTF_8);
            actualSignature = decoder.decode(parts[1]);
        } catch (IllegalArgumentException e) {
            throw BizException.unauthorized("令牌编码非法");
        }

        if (!MessageDigest.isEqual(sign(payload), actualSignature)) {
            throw BizException.unauthorized("令牌签名非法");
        }

        String[] fields = payload.split("\\|");
        if (fields.length != 2) {
            throw BizException.unauthorized("令牌内容非法");
        }
        long expiresEpochSecond;
        try {
            expiresEpochSecond = Long.parseLong(fields[1]);
        } catch (NumberFormatException e) {
            throw BizException.unauthorized("令牌内容非法");
        }
        if (clock.instant().getEpochSecond() > expiresEpochSecond) {
            throw BizException.unauthorized("令牌已过期，请重新登录");
        }
        return fields[0];
    }

    private byte[] sign(String payload) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(secretKey);
            return mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("令牌签名失败", e);
        }
    }
}
