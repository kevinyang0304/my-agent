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
     * <p><b>注意：</b>必须复用与 Boot 启动相同的占位符解析链；若直接 new Binder(sources) 而不挂 PlaceholdersResolver，
     * "${DB_PASSWORD:}" 这类敏感项会被当成字面量原样绑定，测试看似通过、线上取到的却是错误的值。
     *
     * @return 已挂载 application.yml 且配置好占位符解析器的 Binder
     * @throws IOException application.yml 缺失或 YAML 语法非法时抛出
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

    /**
     * 验证 app.agent 下的硬约束（步数、并发、单次超时、工具结果预算、历史窗口、限流、输入长度）能绑定到 AgentProperties。
     * <p><b>注意：</b>键名拼错不会导致启动失败，只会静默回落到字段默认值，使线上限流与超时实际上不生效；
     * 因此这里逐个断言精确数值而非 isPositive()，改动 application.yml 键名或默认值时必须同步修改本用例。
     *
     * @throws IOException 读取 application.yml 失败时抛出
     */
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

    /**
     * 验证 app.model 下的连接超时、读超时与重试次数能绑定到 ModelProperties。
     * <p><b>注意：</b>读超时与重试是外部模型调用雪崩的护栏，kebab-case（如 read-timeout-ms）写错时只会静默取默认值，
     * 表现是请求卡死或无限重试，故断言精确数值；敏感项（如 API Key）必须走环境变量占位符，不得写入 application.yml。
     *
     * @throws IOException 读取 application.yml 失败时抛出
     */
    @Test
    @DisplayName("app.model 超时与重试参数能正确绑定")
    void shouldBindModelProperties() throws IOException {
        ModelProperties properties = binder().bind("app.model", ModelProperties.class).get();

        assertThat(properties.connectTimeoutMs()).isEqualTo(5000);
        assertThat(properties.readTimeoutMs()).isEqualTo(120_000);
        assertThat(properties.maxRetries()).isEqualTo(2);
    }
}
