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

    /**
     * 注入认证所需的仓储、密码编码器与签发能力。
     * <p><b>注意：</b>PasswordEncoder 必须与写入用户时的编码器是同一个 Bean，混用不同强度算法会导致历史密码全部校验失败；
     * 登录只涉及单条账号查询与一次 token 签发，无需事务；事务边界固定在 service 的用例方法上，Controller 与 Repository 一律不加。
     *
     * @param userRepository     用户仓储，用于按用户名定位账号
     * @param passwordEncoder    密码编码器，用于校验明文与散列是否匹配
     * @param tokenService       token 签发服务，负责生成访问令牌与过期时间
     * @param securityProperties 安全配置，用于判定是否为管理员
     */
    public AuthService(UserRepository userRepository,
                       PasswordEncoder passwordEncoder,
                       TokenService tokenService,
                       SecurityProperties securityProperties) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.tokenService = tokenService;
        this.securityProperties = securityProperties;
    }

    /**
     * 校验用户名密码并签发访问 token，同时回填昵称与管理员标记供前端决定入口。
     * <p><b>注意：</b>账号不存在与密码错误必须返回完全一致的提示与错误码，任何差异化都会变成账号枚举漏洞；
     * 被禁用账号在校验密码之前就拦掉，避免通过响应差异探测密码是否正确。
     *
     * @param username 登录名，前后空白会被去除
     * @param password 明文密码，仅用于与存储的散列比对，不落库不打日志
     * @return 登录结果，含 token、过期时间、用户 ID、昵称与是否为管理员
     * @throws BizException 用户名或密码为空、账号不存在、账号被禁用、密码不匹配时抛出
     */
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
