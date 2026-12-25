package com.myagent.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 登录请求。
 *
 * @param username 登录用户名，@NotBlank 拦截 null/空串/纯空白，@Size 上限 64 字符
 * @param password 登录密码明文，@NotBlank 拦截空密码，@Size 上限 128 字符；该字段不允许出现在任何日志中
 */
public record LoginRequest(
        @NotBlank(message = "用户名不能为空")
        @Size(max = 64, message = "用户名长度不能超过 64")
        String username,

        @NotBlank(message = "密码不能为空")
        @Size(max = 128, message = "密码长度不能超过 128")
        String password) {
}
