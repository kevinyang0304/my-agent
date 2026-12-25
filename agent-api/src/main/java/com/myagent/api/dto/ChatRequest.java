package com.myagent.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 对话请求。conversationId 为空表示新建会话。
 *
 * @param conversationId 目标会话 ID，为 null 表示新建会话；@Size 上限 32，只做长度拦截不校验是否存在
 * @param content        用户消息正文，@NotBlank 拦截 null 与纯空白，@Size 上限 4000 字符
 */
public record ChatRequest(
        @Size(max = 32, message = "会话 ID 长度非法")
        String conversationId,

        @NotBlank(message = "消息内容不能为空")
        @Size(max = 4000, message = "消息内容不能超过 4000 个字符")
        String content) {
}
