package com.myagent.core.port.in;

/**
 * 对话命令。conversationId 为空时由服务端新建会话。
 * <p><b>注意：</b>userId 必须由接口层从 token 解析后填入，绝不能直接取前端请求体，
 * 否则任何人都能冒用他人身份读写会话；content 是未过护栏的原始输入，实现层必须先做空值与长度校验。
 *
 * @param userId         请求者用户 ID，来自认证上下文，不信任客户端传入
 * @param conversationId 目标会话 ID，为 null 或空表示新建会话
 * @param content        用户原始输入，未经校验，不能直接发送给模型
 */
public record ChatCommand(String userId, String conversationId, String content) {
}
