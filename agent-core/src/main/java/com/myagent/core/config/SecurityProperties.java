package com.myagent.core.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 安全参数。tokenSecret 必须通过环境变量注入，禁止使用默认值上线。
 */
@ConfigurationProperties(prefix = "app.security")
public record SecurityProperties(
        String tokenSecret,
        @DefaultValue("720") long tokenTtlMinutes,
        @DefaultValue("admin") String adminUsernames,
        @DefaultValue("admin123") String bootstrapAdminPassword) {

    public Set<String> adminUsernameSet() {
        return Arrays.stream(adminUsernames.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toUnmodifiableSet());
    }

    public boolean isAdmin(String username) {
        return username != null && adminUsernameSet().contains(username);
    }
}
