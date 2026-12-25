package com.myagent.core.port.in;

/**
 * 认证用例。
 */
public interface AuthUseCase {

    /**
     * 校验登录名与口令，成功时签发访问 token 并返回用户身份。
     * <p><b>注意：</b>端口是稳定契约，实现类不得反向依赖接口层或框架类型，只允许返回领域对象；
     * 「用户不存在」与「密码错误」必须返回完全一致的提示与错误码，任何差异化都会变成账号枚举漏洞；
     * password 是明文，禁止写日志、禁止透传到下游系统。本方法不做撞库限流，需在实现层或网关层另行补齐。
     *
     * @param username 登录名，前后空白由实现层去除，不能为 null
     * @param password 明文口令，仅用于与存储的散列比对
     * @return 登录结果，含 token、过期时间、用户 ID、昵称与管理员标记
     * @throws com.myagent.common.BizException 参数为空、账号不存在、账号被禁用或口令不匹配时抛出
     */
    LoginResult login(String username, String password);
}
