package com.myagent.core.tool.spi;

import java.util.Map;

/**
 * 工具实现契约。实现类必须是无状态的 Spring Bean，依赖通过构造注入。
 */
public interface Tool {

    /**
     * 返回工具的自描述信息，注册表与提示词装配都依赖它。
     * <p><b>注意：</b>必须返回同一个不可变常量而不是每次 new，注册期会用它做去重与合法性校验；
     * 而且 name 上线后永不修改，改名会让模型侧的工具调用行为突变，等同于一次不兼容的接口变更。
     *
     * @return 工具描述符，name 必须匹配 ^[a-z][a-z0-9_]{2,31}$ 且 description 非空
     */
    ToolDescriptor descriptor();

    /**
     * 执行工具本体，入参已由执行器完成 JSON 解析与 Schema 校验。
     * <p><b>注意：</b>实现必须无状态且线程安全，同一实例会被并发调用，不要在字段里缓存请求数据；
     * 失败请返回 ToolResult.fail 而不是抛异常，抛出的 BizException 会被执行器统一转成 UPSTREAM_ERROR 并丢失错误码语义；
     * 传入参数只能用于模板 + 参数绑定，绝不能拼接进 SQL、Shell 或表达式。
     *
     * @param context   执行上下文，携带用户身份、链路 ID 与截止时间
     * @param arguments 已通过 Schema 校验的参数表，可能为空 Map 但不会为 null
     * @return 统一出参，displayText 会被按 token 预算裁剪后回填给模型
     */
    ToolResult execute(ToolContext context, Map<String, Object> arguments);
}
