package com.myagent.api.dto;

import jakarta.validation.constraints.NotNull;

/**
 * 工具启停请求。
 */
public record ToolToggleRequest(
        @NotNull(message = "enabled 不能为空")
        Boolean enabled) {
}
