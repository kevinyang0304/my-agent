package com.myagent.core.tool.spi;

/**
 * 工具错误码。错误信息面向模型，用于指导其自我纠正，不允许包含堆栈与内部地址。
 */
public enum ToolErrorCode {
    TOOL_NOT_FOUND,
    TOOL_DISABLED,
    PARAM_INVALID,
    PERMISSION_DENIED,
    NEED_CONFIRMATION,
    TIMEOUT,
    RATE_LIMITED,
    RESULT_TOO_LARGE,
    UPSTREAM_ERROR,
    INTERNAL_ERROR
}
