package com.myagent.domain.enums;

/**
 * 工具调用终态。审计与指标都依赖该枚举，禁止写自由文本。
 */
public enum ToolCallStatus {
    SUCCESS,
    FAILED,
    TIMEOUT,
    REJECTED
}
