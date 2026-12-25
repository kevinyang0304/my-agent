package com.myagent.core.port.out;

import com.myagent.domain.model.ToolCallLog;

/**
 * 审计记录端口。实现必须是异步且失败无感，审计不可影响主链路可用性。
 */
public interface AuditRecorder {

    /**
     * 记录一次工具调用的审计日志，供合规追溯与线上排障。
     * <p><b>注意：</b>实现必须异步且失败无感——审计写失败只能打日志，绝不能把异常抛回主链路，
     * 否则日志系统抖动会直接让对话不可用；调用方也不应等待写入结果。
     * log 中不得包含密钥与完整用户隐私原文，只保留必要的摘要与状态。
     *
     * @param log 工具调用日志实体，含调用方、工具名、参数摘要、结果状态与耗时
     */
    void record(ToolCallLog log);
}
