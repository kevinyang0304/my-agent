package com.myagent.api.dto;

import jakarta.validation.constraints.Size;

/**
 * 创建会话请求。标题缺省由服务端生成。
 *
 * @param title 会话标题，允许为 null（由服务端生成默认标题）；@Size 上限 200，注意该注解不拦 null 也不拦空白串
 */
public record ConversationCreateRequest(
        @Size(max = 200, message = "标题长度不能超过 200")
        String title) {
}
