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

    /**
     * 在构造期完成合法性校验与缺省值填充，让"非法工具"无法进入注册表。
     * <p><b>注意：</b>name 的格式校验不是形式主义，它是模型侧调用工具的键，一旦上线永不修改；
     * riskLevel、timeoutMs、version 为 null 或非正数时会被静默替换成 L0/3000/1，而不是报错，
     * 因此漏填风险等级的工具会以"只读"身份被放行，L2/L3 工具务必显式声明。
     *
     * @param name            工具名，必须匹配 ^[a-z][a-z0-9_]{2,31}$
     * @param description     给模型看的说明，需写清何时用、何时不用、返回什么
     * @param parameterSchema JSON Schema，必须是 type=object，否则模型无法生成结构化参数
     * @param riskLevel       风险等级，为 null 时降级为 L0
     * @param timeoutMs       单次执行超时毫秒数，非正数时取 3000
     * @param idempotent      是否幂等，false 表示执行器会强制要求 idempotencyKey
     * @param enabled         静态启用标记，仅作为注册期初始值，运行时状态由注册表另行维护
     * @param version         工具版本号，非正数时取 1
     * @throws IllegalArgumentException name 不合法、description 为空或 parameterSchema 不是 object 时抛出，直接导致启动失败
     */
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

    /**
     * 复制出一个仅改变启用标记的描述符副本，供注册表把静态配置与运行时状态合并后对外输出。
     * <p><b>注意：</b>record 不可变，本方法返回新实例而不是原地修改，因此调用方拿到的是快照，
     * 之后再启停工具不会影响已发出的描述符；不要用返回值的 enabled 反向写回注册表，两者是解耦的。
     *
     * @param value 期望的启用状态
     * @return 除 enabled 外其余字段与原对象完全一致的新描述符
     */
    public ToolDescriptor withEnabled(boolean value) {
        return new ToolDescriptor(name, description, parameterSchema, riskLevel, timeoutMs, idempotent, value, version);
    }
}
