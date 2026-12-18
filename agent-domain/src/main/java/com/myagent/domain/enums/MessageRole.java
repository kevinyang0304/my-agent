package com.myagent.domain.enums;

/**
 * 消息角色。与 OpenAI 消息协议保持一致，TOOL 表示工具执行结果回填。
 */
public enum MessageRole {
    SYSTEM,
    USER,
    ASSISTANT,
    TOOL
}
