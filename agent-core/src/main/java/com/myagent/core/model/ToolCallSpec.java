package com.myagent.core.model;

/**
 * 模型返回的工具调用意图。arguments 为原始 JSON 字符串，解析与校验由工具执行器负责。
 */
public record ToolCallSpec(String id, String name, String arguments) {
}
