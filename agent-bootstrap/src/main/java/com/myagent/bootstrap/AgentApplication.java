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

    /**
     * 启动 Spring Boot 应用，完成六个模块的 Bean 装配与配置绑定。
     * <p><b>注意：</b>scanBasePackages 与 @ConfigurationPropertiesScan 都必须是 com.myagent，
     * 才能覆盖 agent-api、agent-core、agent-domain、agent-infrastructure、agent-common 与本模块的根包；
     * 一旦收窄成 com.myagent.bootstrap，各层组件与 @ConfigurationProperties 不会被注册，
     * 应用仍会"启动成功"，但接口全部 404、依赖全部缺失，排查成本极高。
     *
     * @param args 命令行参数，原样透传给 SpringApplication，本类不做任何解析
     */
    public static void main(String[] args) {
        SpringApplication.run(AgentApplication.class, args);
    }
}
