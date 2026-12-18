package com.myagent.core.port.out;

import java.time.Instant;

/**
 * 签发结果。
 */
public record IssuedToken(String token, Instant expiresAt) {
}
