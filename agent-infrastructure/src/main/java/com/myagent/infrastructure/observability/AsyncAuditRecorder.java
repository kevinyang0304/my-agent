package com.myagent.infrastructure.observability;

import com.myagent.core.port.out.AuditRecorder;
import com.myagent.domain.model.ToolCallLog;
import com.myagent.domain.repository.ToolCallLogRepository;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;

import java.util.Map;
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

    /**
     * 绑定审计仓储，并准备一个按任务创建虚拟线程的执行器。
     * <p><b>注意：</b>执行器在此处一次性创建为 final 字段，全程复用；每来一个审计任务就新建一个线程池
     * 会造成线程与队列无界增长，是这类异步落库实现最常见的泄漏点。
     *
     * @param repository 工具调用日志仓储，审计数据最终由它落库
     */
    public AsyncAuditRecorder(ToolCallLogRepository repository) {
        this.repository = repository;
    }

    /**
     * 把一条审计记录投递到虚拟线程异步落库，主链路立即返回。
     * <p><b>注意：</b>无返回值任务本应使用 {@code execute()}，因为 {@code submit()} 会把异常封进 Future
     * 而被静默吞掉，这里不抛异常是刻意的"失败无感"设计；
     * MDC 基于 ThreadLocal，不会随虚拟线程自动传递，因此提交前先抓取父线程快照，在执行线程内还原，
     * 否则这条异步日志的 traceId/userId 会为空，与主链路断链；
     * traceId 仍以入参 {@code entry.traceId()} 为准，MDC 透传只补日志字段，不能替代审计数据本身；
     * 审计与业务不共享事务，主流程回滚时已写入的审计记录仍会保留。
     *
     * @param entry 待落库的工具调用审计记录，需自带 traceId 等链路信息
     */
    @Override
    public void record(ToolCallLog entry) {
        Map<String, String> mdcSnapshot = MDC.getCopyOfContextMap();
        try {
            executor.submit(() -> {
                Map<String, String> previous = MDC.getCopyOfContextMap();
                if (mdcSnapshot == null) {
                    MDC.clear();
                } else {
                    MDC.setContextMap(mdcSnapshot);
                }
                try {
                    repository.insert(entry);
                } catch (RuntimeException e) {
                    log.warn("工具审计写入失败 tool={} traceId={}", entry.toolName(), entry.traceId(), e);
                } finally {
                    if (previous == null) {
                        MDC.clear();
                    } else {
                        MDC.setContextMap(previous);
                    }
                }
            });
        } catch (RejectedExecutionException e) {
            log.warn("审计线程池已饱和，丢弃本次审计记录 tool={}", entry.toolName());
        }
    }

    /**
     * 容器关闭时停止接收新任务，让已提交的审计尽量执行完。
     * <p><b>注意：</b>shutdown() 只是不再接受新任务，不会等待队列排空，应用退出时仍在途的审计可能丢失；
     * 若要求"停机不丢审计"，需要在此改为 {@code shutdown()} 后再 awaitTermination 并设超时，
     * 但等待时间过长会拖慢发布，权衡点在可接受的丢弃窗口。
     */
    @PreDestroy
    public void shutdown() {
        executor.shutdown();
    }
}
