package com.myagent.bootstrap;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * 应用启动入口。仅做装配，不承载任何业务逻辑。
 */
@SpringBootApplication(scanBasePackages = "com.myagent")
@ConfigurationPropertiesScan("com.myagent")
public class AgentApplication {

    public static void main(String[] args) {
        SpringApplication.run(AgentApplication.class, args);
    }
}
