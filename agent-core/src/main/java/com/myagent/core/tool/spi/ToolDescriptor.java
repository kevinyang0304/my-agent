package com.myagent.core.tool.spi;

import java.util.Map;

/**
 * 工具描述符。构造期完成合法性校验，不合法的工具不允许注册。
 * description 是给模型看的提示词，必须说明何时使用、何时禁用、返回什么。
 */
public record ToolDescriptor(
        String name,
        String description,
        Map<String, Object> parameterSchema,
        ToolRiskLevel riskLevel,
        long timeoutMs,
        boolean idempotent,
        boolean enabled,
        int version) {

    public ToolDescriptor {
        if (name == null || !name.matches("^[a-z][a-z0-9_]{2,31}$")) {
            throw new IllegalArgumentException("工具名必须匹配 ^[a-z][a-z0-9_]{2,31}$，实际为: " + name);
        }
        if (description == null || description.isBlank()) {
            throw new IllegalArgumentException("工具 " + name + " 的 description 不能为空");
        }
        if (parameterSchema == null || !"object".equals(parameterSchema.get("type"))) {
            throw new IllegalArgumentException("工具 " + name + " 的 parameterSchema 必须是 type=object");
        }
        if (riskLevel == null) {
            riskLevel = ToolRiskLevel.L0;
        }
        if (timeoutMs <= 0) {
            timeoutMs = 3000;
        }
        if (version <= 0) {
            version = 1;
        }
    }

    public ToolDescriptor withEnabled(boolean value) {
        return new ToolDescriptor(name, description, parameterSchema, riskLevel, timeoutMs, idempotent, value, version);
    }
}
