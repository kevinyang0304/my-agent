package com.myagent.domain.model;

import java.time.Instant;

/**
 * 提示词模板。按 code + version 管理，支持灰度与回滚。
 */
public record PromptTemplate(
        String id,
        String code,
        int version,
        String content,
        boolean enabled,
        Instant createdAt) {
}
