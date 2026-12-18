package com.myagent.core.model;

import com.myagent.core.tool.spi.ToolDescriptor;

import java.util.List;

/**
 * 模型请求。tools 为空时不传工具定义，避免无谓的 token 消耗。
 */
public record ModelRequest(
        String model,
        List<ModelMessage> messages,
        List<ToolDescriptor> tools,
        double temperature,
        int maxTokens) {

    public ModelRequest withMessages(List<ModelMessage> newMessages) {
        return new ModelRequest(model, List.copyOf(newMessages), tools, temperature, maxTokens);
    }

    public ModelRequest withoutTools() {
        return new ModelRequest(model, messages, List.of(), temperature, maxTokens);
    }
}
