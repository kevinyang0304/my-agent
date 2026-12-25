package com.myagent.core.port.out;

import java.time.Duration;

/**
 * 限流端口。key 为限流维度，limit 为窗口内允许次数。
 */
public interface RateLimiter {

    /**
     * 对指定维度计数一次，并判断本次请求是否放行。
     * <p><b>注意：</b>这是「先计数再判断」，被拒绝的请求同样占用计数，客户端重试风暴会把窗口彻底打满；
     * 实现必须共享计数（如 Redis）而不是进程内 Map，否则横向扩容后实际阈值会被放大成实例数 × limit。
     * window 只在计数器首次创建时生效，对已存在的 key 修改窗口长度不起作用。
     *
     * @param key    限流维度标识，由调用方按业务拼接，禁止直接拼用户可控原文
     * @param limit  窗口内允许的最大次数，小于等于 0 表示全部拒绝
     * @param window 窗口长度，仅在首次创建计数时生效
     * @return 未超限返回 true，超限返回 false
     */
    boolean tryAcquire(String key, int limit, Duration window);
}
