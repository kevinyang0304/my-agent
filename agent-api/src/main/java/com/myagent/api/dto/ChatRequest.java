package com.myagent.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 对话请求。conversationId 为空表示新建会话。
 */
public record ChatRequest(
        @Size(max = 32, message = "会话 ID 长度非法")
        String conversationId,

        @NotBlank(message = "消息内容不能为空")
        @Size(max = 4000, message = "消息内容不能超过 4000 个字符")
        String content) {
}
