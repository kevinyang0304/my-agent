package com.myagent.infrastructure.observability;

import com.myagent.core.port.out.AuditRecorder;
import com.myagent.domain.model.ToolCallLog;
import com.myagent.domain.repository.ToolCallLogRepository;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

/**
 * 异步审计记录器。审计写入失败只记日志，绝不回抛给主流程。
 */
@Component
public class AsyncAuditRecorder implements AuditRecorder {

    private static final Logger log = LoggerFactory.getLogger(AsyncAuditRecorder.class);

    private final ToolCallLogRepository repository;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    public AsyncAuditRecorder(ToolCallLogRepository repository) {
        this.repository = repository;
    }

    @Override
    public void record(ToolCallLog entry) {
        try {
            executor.submit(() -> {
                try {
                    repository.insert(entry);
                } catch (RuntimeException e) {
                    log.warn("工具审计写入失败 tool={} traceId={}", entry.toolName(), entry.traceId(), e);
                }
            });
        } catch (RejectedExecutionException e) {
            log.warn("审计线程池已饱和，丢弃本次审计记录 tool={}", entry.toolName());
        }
    }

    @PreDestroy
    public void shutdown() {
        executor.shutdown();
    }
}
