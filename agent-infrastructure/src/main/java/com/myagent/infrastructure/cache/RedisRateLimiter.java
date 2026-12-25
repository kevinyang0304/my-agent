package com.myagent.infrastructure.cache;

import com.myagent.core.port.out.RateLimiter;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * 基于 Redis 的固定窗口限流。INCR + EXPIRE 原子性足够应对单机场景。
 */
@Component
public class RedisRateLimiter implements RateLimiter {

    private final StringRedisTemplate redisTemplate;

    /**
     * 注入 Redis 字符串模板，用其原子自增能力实现计数型限流。
     * <p><b>注意：</b>限流状态放在 Redis 而非本地内存，是为了让多实例共享同一份计数；
     * 若把实现换成进程内 Map，横向扩容后实际阈值会被放大成"实例数 × limit"。
     *
     * @param redisTemplate Spring 管理的 Redis 客户端，所有计数操作共用它
     */
    public RedisRateLimiter(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    /**
     * 对指定维度做一次计数，并判断是否仍在当前窗口的允许范围内。
     * <p><b>注意：</b>INCR 与 EXPIRE 是两次独立往返而非 Lua 原子执行，若首次 INCR 之后、EXPIRE 之前
     * 进程崩溃或连接断开，该 key 将永不过期，相当于把这个维度永久限流，修复方式是手工删除或改用脚本；
     * 固定窗口在窗口边界存在"两倍突发"问题；另外 Redis 故障时异常会直接向上抛，
     * 相当于 fail-close——限流不可用会导致对话主链路不可用，这点必须与产品预期一致。
     *
     * @param key    限流维度标识，调用方按业务拼接（如 {@code chat:rate:<userId>}），不要放用户可控原文
     * @param limit  窗口内允许的最大次数，小于等于 0 时任何一次请求都会被拒绝
     * @param window 窗口长度，仅在计数器首次创建时生效，对已存在的 key 不生效
     * @return 本次计数未超过 limit 返回 true，超限返回 false
     */
    @Override
    public boolean tryAcquire(String key, int limit, Duration window) {
        Long current = redisTemplate.opsForValue().increment(key);
        if (current != null && current == 1L) {
            redisTemplate.expire(key, window);
        }
        return current != null && current <= limit;
    }
}
