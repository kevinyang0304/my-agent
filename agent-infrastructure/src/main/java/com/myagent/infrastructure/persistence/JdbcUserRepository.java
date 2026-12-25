package com.myagent.infrastructure.persistence;

import com.myagent.domain.enums.UserStatus;
import com.myagent.domain.model.UserAccount;
import com.myagent.domain.repository.UserRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * 用户仓储实现。SQL 全部显式书写，便于审计与索引优化。
 */
@Repository
public class JdbcUserRepository implements UserRepository {

    private static final RowMapper<UserAccount> ROW_MAPPER = (rs, rowNum) -> new UserAccount(
            rs.getString("id"),
            rs.getString("username"),
            rs.getString("password_hash"),
            rs.getString("nickname"),
            UserStatus.valueOf(rs.getString("status")),
            rs.getInt("daily_token_quota"),
            toInstant(rs, "created_at"),
            toInstant(rs, "updated_at"));

    private final JdbcTemplate jdbcTemplate;

    /**
     * 注入共享的 JdbcTemplate，作为 UserRepository 端口的 JDBC 适配器。
     * <p><b>注意：</b>账户数据是鉴权链路的源头，本实现只做数据搬运，不负责密码哈希与状态判断；
     * 明文密码一旦从这里被写进 password_hash 列，后续所有校验都会静默失败，因此加密必须发生在应用服务层。
     *
     * @param jdbcTemplate Spring 管理的 JDBC 模板，内部复用连接池
     */
    public JdbcUserRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * 按主键读取用户账户，是令牌校验后加载当前用户的主路径。
     * <p><b>注意：</b>返回的是完整账户对象，含 password_hash，禁止直接序列化下发到接口响应；
     * 该查询不带状态过滤，已禁用或已删除的用户同样会被查出，是否放行必须由调用方按状态判断。
     *
     * @param id 用户 ID，作为绑定参数传入
     * @return 命中时返回账户，否则返回空的 Optional
     */
    @Override
    public Optional<UserAccount> findById(String id) {
        List<UserAccount> users = jdbcTemplate.query(
                "SELECT * FROM user_account WHERE id = ?", ROW_MAPPER, id);
        return users.stream().findFirst();
    }

    /**
     * 按用户名读取账户，登录流程据此取出哈希做密码比对。
     * <p><b>注意：</b>用户名比较是否区分大小写取决于列的排序规则，在大小写不敏感的配置下
     * "Admin" 与 "admin" 会被视为同一账户，注册时的查重必须与这里的匹配语义保持一致，否则会出现
     * 注册成功但登录串号的情况；查不到用户时不要向客户端区分"用户不存在"和"密码错误"。
     *
     * @param username 登录用户名，作为绑定参数传入
     * @return 命中时返回账户，否则返回空的 Optional
     */
    @Override
    public Optional<UserAccount> findByUsername(String username) {
        List<UserAccount> users = jdbcTemplate.query(
                "SELECT * FROM user_account WHERE username = ?", ROW_MAPPER, username);
        return users.stream().findFirst();
    }

    /**
     * 插入一条新账户记录，主键与时间戳由领域层生成。
     * <p><b>注意：</b>password_hash 必须是 BCrypt 处理后的结果，绝不能传明文；用户名唯一键冲突会抛
     * DuplicateKeyException，仓储不做"先查后插"的幂等处理，并发注册的兜底要依赖数据库约束；
     * 状态以枚举 name() 落库，列长度需覆盖全部枚举取值。
     *
     * @param user 待插入的账户，passwordHash 与 status 不能为 null
     */
    @Override
    public void insert(UserAccount user) {
        jdbcTemplate.update("""
                        INSERT INTO user_account
                            (id, username, password_hash, nickname, status, daily_token_quota, created_at, updated_at)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                        """,
                user.id(), user.username(), user.passwordHash(), user.nickname(),
                user.status().name(), user.dailyTokenQuota(),
                Timestamp.from(user.createdAt()), Timestamp.from(user.updatedAt()));
    }

    /**
     * 把可为空的 DATETIME 列读取成 Instant，供 RowMapper 复用。
     * <p><b>注意：</b>DATETIME(3) 不带时区，getTimestamp 按 JVM 默认时区解释，JVM 与数据库时区不一致会造成整体偏移；
     * 列值为 NULL 时会返回 null 并透传到用户对象，鉴权代码若直接对 createdAt 做运算会抛空指针。
     *
     * @param rs     JDBC 结果集，游标已定位到当前行
     * @param column 时间列名，需与 SELECT 结果列名一致
     * @return 对应时刻；列值为 NULL 时返回 null
     * @throws SQLException 列不存在或结果集已关闭时由驱动抛出，最终由 JdbcTemplate 统一转换为数据访问异常
     */
    private static Instant toInstant(ResultSet rs, String column) throws SQLException {
        Timestamp timestamp = rs.getTimestamp(column);
        return timestamp == null ? null : timestamp.toInstant();
    }
}
