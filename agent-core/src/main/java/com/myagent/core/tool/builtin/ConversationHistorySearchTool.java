package com.myagent.core.tool.builtin;

import com.myagent.common.TextUtils;
import com.myagent.core.tool.spi.AgentTool;
import com.myagent.core.tool.spi.Tool;
import com.myagent.core.tool.spi.ToolContext;
import com.myagent.core.tool.spi.ToolDescriptor;
import com.myagent.core.tool.spi.ToolResult;
import com.myagent.core.tool.spi.ToolRiskLevel;
import com.myagent.domain.enums.MessageRole;
import com.myagent.domain.model.Message;
import com.myagent.domain.repository.MessageRepository;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 历史会话检索工具。查询范围被严格限制在当前用户内，由仓储实现保证 SQL 带 user_id。
 */
@AgentTool
public class ConversationHistorySearchTool implements Tool {

    private static final ToolDescriptor DESCRIPTOR = new ToolDescriptor(
            "search_conversation_history",
            "按关键词检索当前用户的历史会话消息。当用户提到“上次我们聊的”“之前说过的”等需要回溯历史对话时调用。仅能检索当前用户自己的消息。返回命中的消息摘要列表，最多 20 条。",
            Map.of(
                    "type", "object",
                    "properties", Map.of(
                            "keyword", Map.of("type", "string", "minLength", 1, "maxLength", 50,
                                    "description", "检索关键词"),
                            "limit", Map.of("type", "integer", "minimum", 1, "maximum", 20,
                                    "description", "返回条数，缺省 5")),
                    "required", List.of("keyword"),
                    "additionalProperties", false),
            ToolRiskLevel.L1,
            3000L,
            true,
            true,
            1);

    private final MessageRepository messageRepository;

    public ConversationHistorySearchTool(MessageRepository messageRepository) {
        this.messageRepository = messageRepository;
    }

    @Override
    public ToolDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public ToolResult execute(ToolContext context, Map<String, Object> arguments) {
        String keyword = arguments.get("keyword") instanceof String value ? value.trim() : "";
        int limit = arguments.get("limit") instanceof Number number ? number.intValue() : 5;
        limit = Math.max(1, Math.min(20, limit));

        List<Message> messages = messageRepository.searchByUser(context.userId(), keyword, limit);
        if (messages.isEmpty()) {
            return ToolResult.ok(Map.of("total", 0, "items", List.of()),
                    "未找到与「" + keyword + "」相关的历史消息。");
        }

        StringBuilder display = new StringBuilder("找到 ").append(messages.size()).append(" 条相关历史消息：\n");
        List<Map<String, Object>> items = new java.util.ArrayList<>();
        for (Message message : messages) {
            String roleLabel = roleLabel(message.role());
            String snippet = TextUtils.truncate(message.content(), 120);
            display.append("- [").append(roleLabel).append("] ").append(snippet).append('\n');
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("conversationId", message.conversationId());
            item.put("role", message.role().name());
            item.put("snippet", snippet);
            items.add(item);
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("total", messages.size());
        payload.put("items", items);
        return ToolResult.ok(payload, display.toString());
    }

    private String roleLabel(MessageRole role) {
        return switch (role) {
            case USER -> "用户";
            case ASSISTANT -> "助手";
            case TOOL -> "工具";
            case SYSTEM -> "系统";
        };
    }
}
