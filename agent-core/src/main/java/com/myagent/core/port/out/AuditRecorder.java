package com.myagent.core.port.out;

import com.myagent.domain.model.ToolCallLog;

/**
 * 审计记录端口。实现必须是异步且失败无感，审计不可影响主链路可用性。
 */
public interface AuditRecorder {

    void record(ToolCallLog log);
}
