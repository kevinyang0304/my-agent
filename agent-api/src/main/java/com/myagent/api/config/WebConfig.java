package com.myagent.api.config;

import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.List;
import java.util.Map;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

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
     * destroyMethod 设为 shutdown 保证容器关闭时不再堆积任务，但仍会等待已提交任务跑完；
     * 外面必须包一层 {@link MdcPropagatingExecutor}，否则提交到虚拟线程的任务会丢失父线程的
     * traceId 与 userId，导致 Agent 循环、模型网关的日志无法按请求串联。
     *
     * @return 每任务一虚拟线程且自动透传 MDC 上下文的执行器，由 Spring 容器托管生命周期
     */
    @Bean(name = "chatExecutor", destroyMethod = "shutdown")
    public ExecutorService chatExecutor() {
        return new MdcPropagatingExecutor(Executors.newVirtualThreadPerTaskExecutor());
    }

    /**
     * MDC 上下文透传装饰器：提交任务时抓取父线程的 MDC，在执行线程中还原，任务结束后恢复执行线程原有上下文。
     * <p><b>注意：</b>MDC 基于 ThreadLocal，跨线程不会自动传递，这是异步日志缺失 traceId/userId 的根因；
     * 只重写 execute 即可覆盖全部入口——AbstractExecutorService 的 submit/invokeAll 最终都会落到 execute；
     * 任务结束必须「恢复」而非直接 clear，否则底层若换成平台线程池，复用的线程会串上一个请求的上下文；
     * 生产排查时若发现 trace 张冠李戴（同一 traceId 出现在不相干请求）应优先怀疑这里。
     */
    private static final class MdcPropagatingExecutor extends AbstractExecutorService {

        private final ExecutorService delegate;

        MdcPropagatingExecutor(ExecutorService delegate) {
            this.delegate = delegate;
        }

        @Override
        public void execute(Runnable command) {
            Map<String, String> captured = MDC.getCopyOfContextMap();
            delegate.execute(() -> {
                Map<String, String> previous = MDC.getCopyOfContextMap();
                if (captured == null) {
                    MDC.clear();
                } else {
                    MDC.setContextMap(captured);
                }
                try {
                    command.run();
                } finally {
                    if (previous == null) {
                        MDC.clear();
                    } else {
                        MDC.setContextMap(previous);
                    }
                }
            });
        }

        @Override
        public void shutdown() {
            delegate.shutdown();
        }

        @Override
        public List<Runnable> shutdownNow() {
            return delegate.shutdownNow();
        }

        @Override
        public boolean isShutdown() {
            return delegate.isShutdown();
        }

        @Override
        public boolean isTerminated() {
            return delegate.isTerminated();
        }

        @Override
        public boolean awaitTermination(long timeout, TimeUnit unit) throws InterruptedException {
            return delegate.awaitTermination(timeout, unit);
        }
    }
}
