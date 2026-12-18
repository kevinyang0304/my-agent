package com.myagent.core.tool.spi;

import java.util.Map;

/**
 * 工具实现契约。实现类必须是无状态的 Spring Bean，依赖通过构造注入。
 */
public interface Tool {

    ToolDescriptor descriptor();

    ToolResult execute(ToolContext context, Map<String, Object> arguments);
}
