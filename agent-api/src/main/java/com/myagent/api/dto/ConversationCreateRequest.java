package com.myagent.api.dto;

import jakarta.validation.constraints.Size;

/**
 * 创建会话请求。标题缺省由服务端生成。
 */
public record ConversationCreateRequest(
        @Size(max = 200, message = "标题长度不能超过 200")
        String title) {
}
