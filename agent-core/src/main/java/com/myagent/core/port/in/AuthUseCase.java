package com.myagent.core.port.in;

/**
 * 认证用例。
 */
public interface AuthUseCase {

    LoginResult login(String username, String password);
}
