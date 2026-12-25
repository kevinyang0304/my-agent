package com.myagent.api.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Web 层配置：CORS 白名单与对话专用虚拟线程池。
 * 模型调用是长 IO，必须用虚拟线程承载，避免耗尽 Tomcat 工作线程。
 */
@Configuration(proxyBeanMethods = false)
public class WebConfig implements WebMvcConfigurer {

    @Value("${app.web.allowed-origins:*}")
    private String allowedOrigins;

    /**
     * 为 /api/** 注册跨域规则，让前端在独立域名下可直接调用接口。
     * <p><b>注意：</b>allowedOrigins 是按逗号裸分割的，配置项写成 "a.com, b.com" 时第二个域名会带前导空格而匹配失败，
     * 配置里不要留空格；默认值 "*" 只适合本地联调，生产必须通过 app.web.allowed-origins 收敛到具体域名；
     * 该配置不涉及 allowCredentials，前端不要指望靠 Cookie 维持登录态，鉴权走 Bearer 头。
     *
     * @param registry Spring MVC 提供的 CORS 注册器，由框架传入
     */
    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/api/**")
                .allowedOriginPatterns(allowedOrigins.split(","))
                .allowedMethods("GET", "POST", "PUT", "DELETE", "OPTIONS")
                .allowedHeaders("*")
                .maxAge(3600);
    }

    /**
     * 提供承载对话流的虚拟线程池，供 ChatController 异步执行 Agent 循环。
     * <p><b>注意：</b>bean 名 chatExecutor 是契约的一部分，ChatController 按 @Qualifier 精确查找，改名会直接启动失败；
     * 每个任务一条虚拟线程，适合模型调用这类阻塞 IO，不要拿来跑大量 CPU 密集任务；
     * destroyMethod 设为 shutdown 保证容器关闭时不再堆积任务，但仍会等待已提交任务跑完。
     *
     * @return 每任务一虚拟线程的执行器，由 Spring 容器托管生命周期
     */
    @Bean(name = "chatExecutor", destroyMethod = "shutdown")
    public ExecutorService chatExecutor() {
        return Executors.newVirtualThreadPerTaskExecutor();
    }
}
