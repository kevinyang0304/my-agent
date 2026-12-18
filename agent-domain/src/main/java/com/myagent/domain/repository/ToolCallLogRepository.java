package com.myagent.domain.repository;

import com.myagent.domain.model.ToolCallLog;

/**
 * 工具调用审计仓储。写入必须是尽力而为，不允许因审计失败影响主流程。
 */
public interface ToolCallLogRepository {

    void insert(ToolCallLog log);
}
