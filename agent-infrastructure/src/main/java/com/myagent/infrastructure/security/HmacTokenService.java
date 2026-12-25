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

    /**
     * 校验密钥强度并把密钥预编译成 HMAC 用的 SecretKeySpec。
     * <p><b>注意：</b>密钥只能来自环境变量（app.security.token-secret），禁止写进配置文件或代码仓库；
     * 这里在启动期就拦住过短的密钥，避免上线后才发现令牌可被暴力猜测；
     * 密钥本身不得出现在任何日志与异常信息里，本方法抛出的提示也只描述长度要求。
     *
     * @param properties 安全配置，提供 token-secret 与令牌有效期
     * @param clock      统一时间源，用于计算过期时间与校验是否过期
     * @throws IllegalStateException 密钥为 null 或长度不足 16 个字符时抛出，中断应用启动
     */
    public HmacTokenService(SecurityProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
        String secret = properties.tokenSecret();
        if (secret == null || secret.length() < MIN_SECRET_LENGTH) {
            throw new IllegalStateException("app.security.token-secret 长度不能少于 " + MIN_SECRET_LENGTH + " 个字符");
        }
        this.secretKey = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), ALGORITHM);
    }

    /**
     * 为用户签发一个自包含的 HMAC 令牌，服务端不保存任何会话状态。
     * <p><b>注意：</b>payload 用竖线分隔 userId 与过期秒，所以 userId 本身绝不能包含 "|"，
     * 否则 verify 时会被切成三段而判定为"令牌内容非法"；当前用户标识由服务端生成的 ULID 满足该前提，
     * 若将来换成人可编辑的用户名必须先做转义。
     *
     * @param userId 用户标识，需保证不含竖线且非空
     * @return 令牌字符串及其过期时间，过期时间用于下发给前端做续期提示
     */
    @Override
    public IssuedToken issue(String userId) {
        Instant expiresAt = clock.instant().plusSeconds(properties.tokenTtlMinutes() * 60);
        String payload = userId + "|" + expiresAt.getEpochSecond();
        String encodedPayload = encoder.encodeToString(payload.getBytes(StandardCharsets.UTF_8));
        String signature = encoder.encodeToString(sign(payload));
        return new IssuedToken(encodedPayload + "." + signature, expiresAt);
    }

    /**
     * 校验令牌的格式、签名与有效期，通过后返回其携带的用户 ID。
     * <p><b>注意：</b>签名比较使用 MessageDigest.isEqual 走常量时间路径，绝不能用普通字符串 equals，
     * 否则攻击者可通过响应耗时逐字节猜出合法签名；校验顺序必须是"先验签、后解析 payload"，
     * 若反过来，未经验签的内容就会进入业务逻辑；所有失败统一抛出 401 语义的 BizException，
     * 提示信息要足够具体但不能泄露"签名对但已过期"之类的可利用差异之外的信息。
     *
     * @param token 客户端提交的原始令牌，允许为 null 或空白
     * @return 令牌中携带的用户 ID
     * @throws BizException 令牌缺失、格式非法、编码非法、签名不匹配或已过期时抛出，错误码为 UNAUTHORIZED
     */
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

    /**
     * 用预置密钥对 payload 计算 HmacSHA256 签名。
     * <p><b>注意：</b>Mac 实例不是线程安全的，所以每次调用都新建而不能缓存复用，
     * 否则并发校验会互相污染中间状态、产出错误签名；本方法返回的是原始字节，Base64 编码由调用方完成，
     * 两端必须使用同样的无填充 URL 安全编码，否则签名比对必然失败。
     *
     * @param payload 待签名的明文内容，格式为 {@code userId|过期秒}
     * @return 32 字节的 HMAC 摘要
     * @throws IllegalStateException 运行环境不支持 HmacSHA256 或密钥非法时抛出，属于不可恢复的部署问题
     */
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
