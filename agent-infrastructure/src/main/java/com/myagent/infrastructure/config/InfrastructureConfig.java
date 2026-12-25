package com.myagent.infrastructure.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Clock;

/**
 * 基础设施通用 Bean 装配。Clock 统一注入，便于测试替换；密码统一 BCrypt。
 */
@Configuration(proxyBeanMethods = false)
public class InfrastructureConfig {

    /**
     * 提供全局唯一的时间源，所有"当前时间"都从这里取而不是直接调用 Instant.now()。
     * <p><b>注意：</b>使用系统默认时区而非 UTC，目的是让用量统计里按天切分的 {@code LocalDate.now(clock)}
     * 与运维视角的自然日一致；若改成 UTC，日配额会在北京时间早上 8 点重置，与用户认知不符。
     *
     * @return 基于系统默认时区的 Clock 单例，可被测试替换为 Clock.fixed 以冻结时间
     */
    @Bean
    public Clock clock() {
        return Clock.systemDefaultZone();
    }

    /**
     * 提供密码哈希器，注册与登录校验共用同一算法。
     * <p><b>注意：</b>BCrypt 每次 encode 都会生成独立随机盐，因此不能把哈希结果做等值比较来校验密码，
     * 必须调用 {@code matches(raw, encoded)}；另外 BCrypt 按 UTF-8 字节只取前 72 字节，
     * 超长密码会被静默截断，不要依赖超长口令提升强度。
     *
     * @return BCrypt 实现的密码编码器，强度使用 Spring Security 默认值 10
     */
    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
