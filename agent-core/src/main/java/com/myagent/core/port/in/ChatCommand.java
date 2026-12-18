package com.myagent.core.port.in;

/**
 * 对话命令。conversationId 为空时由服务端新建会话。
 */
public record ChatCommand(String userId, String conversationId, String content) {
}
