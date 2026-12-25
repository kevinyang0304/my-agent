package com.myagent.domain.repository;

import com.myagent.domain.model.UserAccount;

import java.util.Optional;

/**
 * 用户仓储。只暴露领域对象，不泄漏任何 ORM 类型。
 */
public interface UserRepository {

    /**
     * 按主键读取用户账户。
     * <p><b>注意：</b>返回对象里带着 passwordHash，只适合认证与内部管理链路使用；
     * 任何要序列化透出给前端的路径都必须先剥离该字段，否则等于把口令哈希直接交给客户端。
     *
     * @param id 用户 ID
     * @return 存在时返回账户，否则返回 Optional.empty()
     */
    Optional<UserAccount> findById(String id);

    /**
     * 按登录名读取用户，是登录认证的查询方式。
     * <p><b>注意：</b>username 的唯一性由数据库唯一索引保证，仓储层不去重也不做大小写归一化；
     * 调用方必须让"查不到"和"密码错误"返回同一种提示，否则会暴露哪些账号真实存在。
     *
     * @param username 登录名，是否区分大小写取决于数据库排序规则
     * @return 存在时返回账户，否则返回 Optional.empty()
     */
    Optional<UserAccount> findByUsername(String username);

    /**
     * 持久化新注册的用户账户。
     * <p><b>注意：</b>passwordHash 必须是调用方已加盐哈希后的结果，仓储不做任何加密或校验；
     * id 或 username 撞唯一约束会直接抛数据库异常，注册流程要把它转成"用户已存在"的业务错误而不是 500。
     *
     * @param user 待插入的账户，id 与 createdAt/updatedAt 不能为 null
     */
    void insert(UserAccount user);
}
