package com.myagent.domain.repository;

import com.myagent.domain.model.ToolCallLog;

/**
 * 工具调用审计仓储。写入必须是尽力而为，不允许因审计失败影响主流程。
 */
public interface ToolCallLogRepository {

    /**
     * 追加一条工具调用审计记录，供事后追责与指标统计。
     * <p><b>注意：</b>这是尽力而为的旁路写入，实现方不得把它并入主业务事务，审计失败只能记日志，
     * 不能反过来让已经成功的工具调用回滚；方法也没有返回值来表达成败，别在这里做失败重试死循环。
     *
     * @param log 审计记录，id 与 createdAt 需由调用方填好，不能为 null
     */
    void insert(ToolCallLog log);
}
