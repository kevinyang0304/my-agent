package com.myagent.core.service;

import com.myagent.common.BizException;
import com.myagent.common.TextUtils;
import com.myagent.core.config.SecurityProperties;
import com.myagent.core.port.in.AuthUseCase;
import com.myagent.core.port.in.LoginResult;
import com.myagent.core.port.out.IssuedToken;
import com.myagent.core.port.out.TokenService;
import com.myagent.domain.enums.UserStatus;
import com.myagent.domain.model.UserAccount;
import com.myagent.domain.repository.UserRepository;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

/**
 * 认证实现。用户名不存在与密码错误返回同一提示，避免账号枚举。
 */
@Service
public class AuthService implements AuthUseCase {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final TokenService tokenService;
    private final SecurityProperties securityProperties;

    public AuthService(UserRepository userRepository,
                       PasswordEncoder passwordEncoder,
                       TokenService tokenService,
                       SecurityProperties securityProperties) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.tokenService = tokenService;
        this.securityProperties = securityProperties;
    }

    @Override
    public LoginResult login(String username, String password) {
        if (!TextUtils.hasText(username) || !TextUtils.hasText(password)) {
            throw BizException.invalidParam("用户名和密码不能为空");
        }
        UserAccount user = userRepository.findByUsername(username.strip())
                .orElseThrow(() -> BizException.unauthorized("用户名或密码错误"));
        if (user.status() == UserStatus.DISABLED) {
            throw BizException.forbidden("账号已被禁用");
        }
        if (!passwordEncoder.matches(password, user.passwordHash())) {
            throw BizException.unauthorized("用户名或密码错误");
        }
        IssuedToken issued = tokenService.issue(user.id());
        return new LoginResult(
                issued.token(),
                issued.expiresAt(),
                user.id(),
                user.nickname(),
                securityProperties.isAdmin(user.username()));
    }
}
