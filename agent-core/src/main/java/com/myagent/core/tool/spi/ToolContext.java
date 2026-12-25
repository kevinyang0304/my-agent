package com.myagent.core.tool.spi;

import java.time.Instant;

/**
 * 工具执行上下文。身份、链路与截止时间都从这里传递，禁止使用静态上下文。
 */
public record ToolContext(
        String userId,
        String conversationId,
        String traceId,
        Instant deadline,
        boolean confirmed,
        String locale) {

    /**
     * 用最少的必要信息快速构造上下文，默认未确认、语言为 zh-CN。
     * <p><b>注意：</b>confirmed 固定为 false，因此用本方法构造的上下文只能驱动 L0/L1 工具，
     * L2 及以上会被执行器的确认校验拦下；身份相关数据全部走参数传递，禁止改成 ThreadLocal 或静态变量，
     * 否则异步工具线程里会拿到别的用户身份。
     *
     * @param userId         发起调用的用户 ID，L1 工具据此做数据权限过滤
     * @param conversationId 所属会话 ID，用于审计归集
     * @param traceId        链路 ID，缺失时上层应传 "unknown" 而不是 null
     * @param deadline       整轮对话的截止时刻，工具执行超时会取它与自身超时的较小值
     * @return 未确认状态的执行上下文
     */
    public static ToolContext of(String userId, String conversationId, String traceId, Instant deadline) {
        return new ToolContext(userId, conversationId, traceId, deadline, false, "zh-CN");
    }
}
