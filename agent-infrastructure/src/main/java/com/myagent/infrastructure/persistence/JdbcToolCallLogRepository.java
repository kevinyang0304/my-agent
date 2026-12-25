package com.myagent.infrastructure.persistence;

import com.myagent.domain.model.ToolCallLog;
import com.myagent.domain.repository.ToolCallLogRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;

/**
 * 工具审计仓储实现。由异步记录器调用，单条插入，不参与业务事务。
 */
@Repository
public class JdbcToolCallLogRepository implements ToolCallLogRepository {

    private final JdbcTemplate jdbcTemplate;

    /**
     * 注入共享的 JdbcTemplate，作为审计日志的写入适配器。
     * <p><b>注意：</b>本仓储会被虚拟线程上的异步审计器调用，每次调用都从连接池借连接，
     * 高并发下若审计量超过池容量，会拖慢同一池中的业务查询，容量规划需要把审计写入计入。
     *
     * @param jdbcTemplate Spring 管理的 JDBC 模板，内部复用连接池
     */
    public JdbcToolCallLogRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * 追加一条工具调用审计记录，字段与列一一对应、全量插入。
     * <p><b>注意：</b>本方法在异步审计线程上执行，与业务事务无关，主流程回滚不会连带撤销这条记录；
     * args_digest/result_digest 列存的是脱敏摘要而非原始入参与出参，写之前必须完成摘要计算，
     * 把原文灌进来就等于把敏感数据落盘；status 用枚举 name() 写入，列长度必须覆盖所有取值。
     *
     * @param log 待写入的审计记录，除可空字段外均需非 null
     */
    @Override
    public void insert(ToolCallLog log) {
        jdbcTemplate.update("""
                        INSERT INTO tool_call_log
                            (id, conversation_id, message_id, tool_name, args_digest, result_digest,
                             status, error_code, latency_ms, trace_id, created_at)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """,
                log.id(), log.conversationId(), log.messageId(), log.toolName(),
                log.argsDigest(), log.resultDigest(), log.status().name(), log.errorCode(),
                log.latencyMs(), log.traceId(), Timestamp.from(log.createdAt()));
    }
}
