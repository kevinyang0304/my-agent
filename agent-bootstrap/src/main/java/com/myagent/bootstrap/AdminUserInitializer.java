package com.myagent.bootstrap;

import com.myagent.common.Ids;
import com.myagent.core.config.SecurityProperties;
import com.myagent.domain.enums.UserStatus;
import com.myagent.domain.model.UserAccount;
import com.myagent.domain.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;

/**
 * 管理员账号初始化。仅在账号不存在时创建，不会覆盖已有密码。
 */
@Component
public class AdminUserInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminUserInitializer.class);

    private static final int ADMIN_DAILY_TOKEN_QUOTA = 1_000_000;

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final SecurityProperties securityProperties;
    private final Clock clock;

    /**
     * 注入初始化所需的仓储端口、编码器与配置，全部由 Spring 容器提供，便于测试时替换为替身。
     * <p><b>注意：</b>构造器里只允许赋值，不允许查询或写入数据库——此时容器尚未刷新完成，
     * 抛出的异常会被包装成 BeanCreationException，真正原因被层层包裹，很难定位；
     * 一切初始化动作都必须留到 {@link #run(ApplicationArguments)} 中执行。
     *
     * @param userRepository 用户存储端口，用于按用户名判重并插入管理员账号
     * @param passwordEncoder 密码编码器，保证写入存储的是哈希而非明文
     * @param securityProperties 安全配置，提供管理员用户名集合与初始密码
     * @param clock 时钟，用于生成账号的创建时间与更新时间，测试中可注入固定时钟
     */
    public AdminUserInitializer(UserRepository userRepository,
                                PasswordEncoder passwordEncoder,
                                SecurityProperties securityProperties,
                                Clock clock) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.securityProperties = securityProperties;
        this.clock = clock;
    }

    /**
     * 容器启动完成后确保系统中存在一个可登录的管理员账号，避免新环境部署后无人可登录。
     * <p><b>注意：</b>本方法必须保持幂等——按用户名查到账号已存在就立即返回，绝不能改成 update 或重置密码，
     * 否则每次重启都会把运维已经改过的密码覆盖回初始值，等于周期性削弱系统安全性。
     * 初始密码只能来自环境变量（securityProperties.bootstrapAdminPassword()），严禁硬编码进代码或 application.yml。
     * 初始化失败时异常会向外抛出并中断启动，这是有意设计：宁可启动失败并报警，也不要留下一个谁都进不去的系统；
     * 若后续要改成"仅告警不阻塞"，必须确认该环境确实存在其它可用的管理员开通渠道。
     *
     * @param args 启动参数，本方法不读取其中任何内容，仅用于满足 ApplicationRunner 契约
     */
    @Override
    public void run(ApplicationArguments args) {
        String adminUsername = securityProperties.adminUsernameSet().stream()
                .findFirst()
                .orElse("admin");
        if (userRepository.findByUsername(adminUsername).isPresent()) {
            return;
        }
        Instant now = clock.instant();
        UserAccount admin = new UserAccount(
                Ids.newId(),
                adminUsername,
                passwordEncoder.encode(securityProperties.bootstrapAdminPassword()),
                "管理员",
                UserStatus.ACTIVE,
                ADMIN_DAILY_TOKEN_QUOTA,
                now,
                now);
        userRepository.insert(admin);
        log.info("已初始化默认管理员账号: {}，请立即通过环境变量 ADMIN_PASSWORD 修改初始密码", adminUsername);
    }
}
