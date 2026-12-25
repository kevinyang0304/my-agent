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

    /**
     * 注入消息仓储，检索的用户范围完全由执行上下文决定。
     * <p><b>注意：</b>本工具不持有任何用户相关状态，隔离依赖 searchByUser 的 SQL 里带 user_id；
     * 若将来换成不带用户条件的检索方法，这里会立刻变成越权读取他人历史，改动仓储签名时必须同步检查。
     *
     * @param messageRepository 消息仓储，需提供按用户与关键词检索的能力
     */
    public ConversationHistorySearchTool(MessageRepository messageRepository) {
        this.messageRepository = messageRepository;
    }

    /**
     * 返回固定描述符，把检索范围与返回条数上限写进给模型的说明里。
     * <p><b>注意：</b>description 中的"最多 20 条"必须与 Schema 里 limit 的 maximum 以及代码中的夹取上限保持一致，
     * 三处不一致时模型会按最宽松的那处预期，结果长度超出预算后被执行器截断，回答反而残缺。
     *
     * @return 工具描述符常量，风险等级 L1、幂等、超时 3000ms
     */
    @Override
    public ToolDescriptor descriptor() {
        return DESCRIPTOR;
    }

    /**
     * 按关键词检索当前用户的历史消息，并把每条内容压成短摘要后回填。
     * <p><b>注意：</b>keyword 会传给仓储做模糊匹配，绝不能自己拼进 SQL，必须由仓储用参数绑定传参，否则就是注入面；
     * limit 在这里再夹一次 [1,20]，因为模型可能绕过 Schema 直接给出越界值；
     * 每条内容截断到 120 字符，是为了让 20 条命中的总量落在回填 token 预算内，改大这个值会触发执行器的整体截断。
     *
     * @param context   执行上下文，userId 是检索范围的唯一依据
     * @param arguments 已校验的参数，keyword 必填、limit 缺省 5
     * @return 命中条数与摘要列表；无命中时返回空列表而不是错误
     */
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

    /**
     * 把消息角色枚举翻成模型可读的中文标签。
     * <p><b>注意：</b>这是穷尽式 switch，MessageRole 新增常量时这里必须同步补齐，否则编译期就会报错——
     * 保留这种写法而不是 default 兜底，正是为了让遗漏在编译期暴露；返回值会直接进入回填文本，不要塞入内部枚举名。
     *
     * @param role 消息角色枚举，非 null
     * @return 中文角色标签
     */
    private String roleLabel(MessageRole role) {
        return switch (role) {
            case USER -> "用户";
            case ASSISTANT -> "助手";
            case TOOL -> "工具";
            case SYSTEM -> "系统";
        };
    }
}
