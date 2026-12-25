package com.myagent.core.model;

/**
 * 模型返回的工具调用意图。arguments 为原始 JSON 字符串，解析与校验由工具执行器负责。
 * <p><b>注意：</b>arguments 是模型生成的不可信文本，可能不是合法 JSON、可能缺字段、也可能带多余字段，
 * 任何地方都不能假设它可直接反序列化成功；id 由上游生成，必须原样回填到 tool 消息，否则对话会断裂。
 *
 * @param id        上游生成的调用 ID，回填工具结果时用于配对，不能重新生成
 * @param name      工具名，需与注册表中的 name 精确匹配，大小写敏感
 * @param arguments 原始 JSON 参数串，可能为 null 或非法 JSON，交由工具执行器解析与校验
 */
public record ToolCallSpec(String id, String name, String arguments) {
}
