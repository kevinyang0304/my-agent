package com.myagent.core.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 模型接入参数。协议固定为 OpenAI 兼容格式，换供应商只改配置。
 */
@ConfigurationProperties(prefix = "app.model")
public record ModelProperties(
        String baseUrl,
        String apiKey,
        String model,
        @DefaultValue("0.7") double temperature,
        @DefaultValue("2048") int maxTokens,
        @DefaultValue("5000") int connectTimeoutMs,
        @DefaultValue("120000") int readTimeoutMs,
        @DefaultValue("2") int maxRetries) {
}
