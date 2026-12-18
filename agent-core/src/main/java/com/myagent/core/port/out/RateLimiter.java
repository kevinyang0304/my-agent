package com.myagent.core.port.out;

import java.time.Duration;

/**
 * 限流端口。key 为限流维度，limit 为窗口内允许次数。
 */
public interface RateLimiter {

    boolean tryAcquire(String key, int limit, Duration window);
}
