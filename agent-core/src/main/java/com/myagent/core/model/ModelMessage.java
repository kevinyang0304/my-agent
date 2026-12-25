package com.myagent.core.model;

import java.util.List;

/**
 * 模型消息。结构对齐 OpenAI 协议，assistant 可携带 tool_calls，tool 消息通过 toolCallId 关联。
 * <p><b>注意：</b>五个字段里有四个是按角色按需使用的：只有 tool 消息带 toolCallId 与 toolName，
 * 只有 assistant 可能带 toolCalls，其余场景必须为 null，随意填充会让上游判定结构非法。
 *
 * @param role      角色，取 system、user、assistant、tool 之一，大小写敏感
 * @param content   文本内容，assistant 只调工具时可为空串，落库回放时也可能为 null
 * @param toolCallId 仅 tool 消息使用，必须等于对应 ToolCallSpec 的 id
 * @param toolName   仅 tool 消息使用，便于模型识别结果来源
 * @param toolCalls  仅 assistant 消息使用，本轮下发的工具调用列表，其余角色为 null
 */
public record ModelMessage(
        String role,
        String content,
        String toolCallId,
        String toolName,
        List<ToolCallSpec> toolCalls) {

    /**
     * 构造系统提示词消息，用于注入助手角色设定与工具使用规则。
     * <p><b>注意：</b>系统提示词应位于消息列表首位，部分兼容实现不保证识别多条 system；
     * 更关键的是内容必须是服务端受控文本，绝不能把用户输入拼接进来，否则等于把注入入口直接交给用户。
     *
     * @param content 系统提示词正文，由 PromptAssembler 提供，不允许为 null
     * @return role 为 system 的消息
     */
    public static ModelMessage system(String content) {
        return new ModelMessage("system", content, null, null, null);
    }

    /**
     * 构造用户消息，代表本轮的提问或补充说明。
     * <p><b>注意：</b>content 必须是已过 Guardrail.checkInput 校验与长度限制的文本；
     * 每条 user 消息都会占用历史窗口与 token 预算，历史回填时不要重复塞入同一条提问。
     *
     * @param content 用户输入正文，不允许为 null
     * @return role 为 user 的消息
     */
    public static ModelMessage user(String content) {
        return new ModelMessage("user", content, null, null, null);
    }

    /**
     * 构造纯文本的助手消息，主要用于历史回放与最终答案落库。
     * <p><b>注意：</b>若该轮助手实际发起过工具调用，必须改用 assistantWithToolCalls 回填，
     * 否则随后的 tool 消息会失去父级 assistant 关联，上游会直接以 400 拒绝整段对话。
     *
     * @param content 助手输出文本，落库内容可能为 null 或空串
     * @return role 为 assistant 且不含工具调用的消息
     */
    public static ModelMessage assistant(String content) {
        return new ModelMessage("assistant", content, null, null, null);
    }

    /**
     * 构造携带工具调用意图的助手消息，作为 tool 结果消息的父级。
     * <p><b>注意：</b>toolCalls 中每个 id 都必须与紧随其后的 tool 消息 toolCallId 一一对应且顺序一致，
     * 少一条或多一条都会让上游判定对话结构非法；只思考不说话的轮次 content 可能为空串，这是合法值，不要替换成 null。
     *
     * @param content   本轮助手输出的文本，可能为空串
     * @param toolCalls 本轮下发的工具调用列表，通常已被 maxParallelTools 截断
     * @return role 为 assistant 且带 tool_calls 的消息
     */
    public static ModelMessage assistantWithToolCalls(String content, List<ToolCallSpec> toolCalls) {
        return new ModelMessage("assistant", content, null, null, toolCalls);
    }

    /**
     * 构造工具结果消息，把执行结果回填给模型继续推理。
     * <p><b>注意：</b>toolCallId 必须与上游返回的 call.id 完全一致，自行生成或改写会让模型认为工具没有返回；
     * content 必须已过 Guardrail.sanitizeToolOutput 并控制在 toolResultTokenBudget 内，否则工具输出里的指令性文本会被当成系统指令执行。
     *
     * @param toolCallId 对应的工具调用 ID，来自 ToolCallSpec.id()
     * @param toolName   工具名，用于模型理解结果来源
     * @param content    回填内容，失败时应写明失败原因而不是空串
     * @return role 为 tool 的消息
     */
    public static ModelMessage tool(String toolCallId, String toolName, String content) {
        return new ModelMessage("tool", content, toolCallId, toolName, null);
    }
}
