package com.myagent.bootstrap;

import com.myagent.core.config.AgentProperties;
import com.myagent.core.config.ModelProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.bind.PlaceholdersResolver;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.PropertySourcesPropertyResolver;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 配置绑定测试。application.yml 是线上故障高发点，这里在构建期就验证键名与类型能正确绑定。
 */
class ConfigBindingTest {

    /**
     * 与真实启动保持一致：先用 PropertyResolver 解析 ${KEY:default} 占位符，再交给 Binder 绑定。
     */
    private static Binder binder() throws IOException {
        MutablePropertySources sources = new MutablePropertySources();
        new YamlPropertySourceLoader()
                .load("application", new ClassPathResource("application.yml"))
                .forEach(sources::addLast);
        PropertySourcesPropertyResolver resolver = new PropertySourcesPropertyResolver(sources);
        resolver.setIgnoreUnresolvableNestedPlaceholders(true);
        PlaceholdersResolver placeholders = value ->
                value instanceof String text ? resolver.resolvePlaceholders(text) : value;
        return new Binder(ConfigurationPropertySources.from(sources), placeholders);
    }

    @Test
    @DisplayName("app.agent 硬约束能正确绑定")
    void shouldBindAgentProperties() throws IOException {
        AgentProperties properties = binder().bind("app.agent", AgentProperties.class).get();

        assertThat(properties.maxSteps()).isEqualTo(5);
        assertThat(properties.maxParallelTools()).isEqualTo(3);
        assertThat(properties.totalTimeoutMs()).isEqualTo(60_000);
        assertThat(properties.toolResultTokenBudget()).isEqualTo(1500);
        assertThat(properties.historyWindow()).isEqualTo(20);
        assertThat(properties.userRequestLimitPerMinute()).isEqualTo(30);
        assertThat(properties.maxUserInputChars()).isEqualTo(4000);
    }

    @Test
    @DisplayName("app.model 超时与重试参数能正确绑定")
    void shouldBindModelProperties() throws IOException {
        ModelProperties properties = binder().bind("app.model", ModelProperties.class).get();

        assertThat(properties.connectTimeoutMs()).isEqualTo(5000);
        assertThat(properties.readTimeoutMs()).isEqualTo(120_000);
        assertThat(properties.maxRetries()).isEqualTo(2);
    }
}
