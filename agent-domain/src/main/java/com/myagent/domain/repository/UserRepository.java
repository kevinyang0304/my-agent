package com.myagent.domain.repository;

import com.myagent.domain.model.UserAccount;

import java.util.Optional;

/**
 * 用户仓储。只暴露领域对象，不泄漏任何 ORM 类型。
 */
public interface UserRepository {

    Optional<UserAccount> findById(String id);

    Optional<UserAccount> findByUsername(String username);

    void insert(UserAccount user);
}
