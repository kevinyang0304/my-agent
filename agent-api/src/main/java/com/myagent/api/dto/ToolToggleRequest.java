package com.myagent.api.dto;

import jakarta.validation.constraints.NotNull;

/**
 * 工具启停请求。
 *
 * @param enabled 目标启停状态，@NotNull 强制必须显式传值；这里刻意用包装类型 Boolean 而非 boolean，
 *                否则字段缺失时会被静默反序列化成 false 并误停用工具
 */
public record ToolToggleRequest(
        @NotNull(message = "enabled 不能为空")
        Boolean enabled) {
}
