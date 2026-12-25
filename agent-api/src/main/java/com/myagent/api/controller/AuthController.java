package com.myagent.api.controller;

import com.myagent.common.ApiResponse;
import com.myagent.core.port.in.AuthUseCase;
import com.myagent.core.port.in.LoginResult;
import com.myagent.api.dto.LoginRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 认证接口。登录是唯一免鉴权入口。
 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthUseCase authUseCase;

    /**
     * 注入认证用例，接口层只依赖 core 的入站端口。
     * <p><b>注意：</b>依赖必须来自 core.port.in，不能在接口层直接引用 infrastructure 的令牌实现，
     * 否则分层被击穿后替换认证方式要连 Controller 一起改。
     *
     * @param authUseCase 认证用例，负责校验凭证并签发令牌
     */
    public AuthController(AuthUseCase authUseCase) {
        this.authUseCase = authUseCase;
    }

    /**
     * 校验用户名密码并签发访问令牌。
     * <p><b>注意：</b>这是全站唯一免鉴权入口（AuthFilter 白名单硬编码了该路径），改路径必须同步改白名单，
     * 否则登录会被当成匿名请求拦成 401；"用户不存在"与"密码错误"必须在 AuthUseCase 内归一成同一错误码，
     * 接口层不要分别提示，否则响应差异可被用来枚举有效用户名；
     * 密码只以普通字符串入参，不要在此处打日志或写进 traceId 相关上下文。
     *
     * @param request 登录请求体，已通过 @Valid 校验非空与长度
     * @return 含令牌与用户信息的统一响应
     */
    @PostMapping("/login")
    public ApiResponse<LoginResult> login(@Valid @RequestBody LoginRequest request) {
        return ApiResponse.ok(authUseCase.login(request.username(), request.password()));
    }
}
