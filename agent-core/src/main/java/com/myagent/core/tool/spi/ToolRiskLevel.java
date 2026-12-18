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

    ToolRiskLevel(boolean write) {
        this.write = write;
    }

    public boolean isWrite() {
        return write;
    }

    public boolean requiresConfirmation() {
        return this == L2 || this == L3;
    }
}
