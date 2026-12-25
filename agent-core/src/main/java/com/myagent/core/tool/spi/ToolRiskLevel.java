package com.myagent.core.tool.spi;

/**
 * 工具风险等级。等级决定是否需要确认、是否必须带幂等键。
 */
public enum ToolRiskLevel {

    /** 只读公开数据，无副作用 */
    L0(false),
    /** 只读私有数据，需要数据权限过滤 */
    L1(false),
    /** 写操作，产生持久化副作用 */
    L2(true),
    /** 高危操作：资金、外发、删除、权限变更 */
    L3(true);

    private final boolean write;

    /**
     * 绑定等级与"是否写操作"的对应关系，避免在调用处用 switch 重复判断。
     * <p><b>注意：</b>write 标记在枚举常量声明时就固定下来，新增等级必须同步给出该值，
     * 一旦写错，执行器的循环检测与幂等校验都会失效。
     *
     * @param write 该等级是否会产生持久化副作用
     */
    ToolRiskLevel(boolean write) {
        this.write = write;
    }

    /**
     * 判断该等级是否属于写操作，供需要区分只读与写入的流程使用。
     * <p><b>注意：</b>L1（只读私有数据）返回 false，但并不意味着可以免去数据权限过滤，
     * 它只是"没有副作用"，越权读取依然是安全问题。
     *
     * @return L2、L3 返回 true，L0、L1 返回 false
     */
    public boolean isWrite() {
        return write;
    }

    /**
     * 判断该等级是否必须先取得用户确认才能执行。
     * <p><b>注意：</b>本方法只回答"要不要确认"，L3 与 L2 的差异体现在确认后的处理上（外发、删除、资金类操作还需更严格的审计与人工复核），
     * 不要把 L3 简化成"确认一下就能跑"；执行器在确认缺失时直接返回 NEED_CONFIRMATION 中断本轮工具调用。
     *
     * @return L2、L3 返回 true，L0、L1 返回 false
     */
    public boolean requiresConfirmation() {
        return this == L2 || this == L3;
    }
}
