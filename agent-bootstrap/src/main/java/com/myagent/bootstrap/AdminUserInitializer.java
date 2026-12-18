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

    public AdminUserInitializer(UserRepository userRepository,
                                PasswordEncoder passwordEncoder,
                                SecurityProperties securityProperties,
                                Clock clock) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.securityProperties = securityProperties;
        this.clock = clock;
    }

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
