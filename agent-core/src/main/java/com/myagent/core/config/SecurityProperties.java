package com.myagent.core.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 安全参数。tokenSecret 必须通过环境变量注入，禁止使用默认值上线。
 * <p><b>注意：</b>bootstrapAdminPassword 的默认值只服务于本地开发，生产环境必须用环境变量覆盖，
 * 否则等同于公开管理员口令；tokenSecret 一旦泄露，所有已签发 token 都必须视为失效，只能靠改密钥强制全量登出。
 *
 * @param tokenSecret            令牌签名密钥，必须来自环境变量，长度不足会被实现层拒绝或降低安全性
 * @param tokenTtlMinutes        令牌有效期（分钟），默认 720 即 12 小时，过期后必须重新登录
 * @param adminUsernames         管理员用户名逗号分隔列表，默认 admin，决定谁能进入工具治理接口
 * @param bootstrapAdminPassword 初始化管理员口令，仅首次建号使用，生产环境必须覆盖默认值
 */
@ConfigurationProperties(prefix = "app.security")
public record SecurityProperties(
        String tokenSecret,
        @DefaultValue("720") long tokenTtlMinutes,
        @DefaultValue("admin") String adminUsernames,
        @DefaultValue("admin123") String bootstrapAdminPassword) {

    /**
     * 解析管理员用户名白名单，供鉴权环节判断当前用户是否具备工具治理等管理权限。
     * <p><b>注意：</b>每次调用都会重新 split 并构建新的不可变 Set，属于热路径上的重复计算，
     * 需要高频判断时应在调用方缓存结果；逗号分隔串中的空白会被 trim、空项会被丢弃（"admin,, root " 等价于 {admin, root}），
     * 但比较是大小写敏感的，配置成 Admin 不会匹配登录名 admin。
     *
     * @return 去空白后的管理员用户名不可变集合；配置为空串时返回空集合而不是 null
     */
    public Set<String> adminUsernameSet() {
        return Arrays.stream(adminUsernames.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toUnmodifiableSet());
    }

    /**
     * 判断给定登录名是否落在管理员白名单内。
     * <p><b>注意：</b>username 为 null 时直接返回 false 而非抛异常，因此未登录场景可安全调用；
     * 本方法只完成名单匹配，不代表身份已认证，绝不能替代 token 校验或作为唯一授权依据。
     *
     * @param username 待判断的登录名，允许为 null
     * @return 命中白名单返回 true；username 为 null 或未命中时返回 false
     */
    public boolean isAdmin(String username) {
        return username != null && adminUsernameSet().contains(username);
    }
}
