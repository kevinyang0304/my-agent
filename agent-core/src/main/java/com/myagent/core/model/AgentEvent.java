package com.myagent.core.model;

import com.myagent.domain.value.TokenUsage;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 推送给客户端的 Agent 事件。type 与 SSE 事件名一致，payload 为结构化数据。
 * <p><b>注意：</b>type 与 payload 的字段名都是前端契约，改名等同于破坏性接口变更；
 * payload 用 LinkedHashMap 保证字段顺序稳定，便于日志比对与前端调试，不要换成 HashMap。
 *
 * @param type    事件类型，取值限定为 TYPE_* 常量，同时作为 SSE 的 event 名
 * @param payload 事件体，键名与前端约定一致，允许为 null 表示无附加数据
 */
public record AgentEvent(String type, Map<String, Object> payload) {

    public static final String TYPE_TEXT = "text";
    public static final String TYPE_TOOL_START = "tool_start";
    public static final String TYPE_TOOL_END = "tool_end";
    public static final String TYPE_DONE = "done";
    public static final String TYPE_ERROR = "error";

    /**
     * 构造一个文本增量事件，把模型流式输出的一块内容立刻推给前端。
     * <p><b>注意：</b>delta 是增量片段而非整句，前端必须做追加拼接，覆盖写会丢掉前文；
     * 片段也可能是空串，不能靠「收到空 delta」判断结束，结束只以 done 事件为准。
     *
     * @param delta 本次新增的文本片段，允许为空串，语义上不为 null
     * @return type 为 text 的事件
     */
    public static AgentEvent text(String delta) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("delta", delta);
        return new AgentEvent(TYPE_TEXT, body);
    }

    /**
     * 构造工具开始执行事件，让前端能立刻展示「正在调用某工具」的中间态。
     * <p><b>注意：</b>本事件在工具真正执行前发出，若工具阻塞到超时，前端可能只收到 start 而永远等不到 end，
     * 因此前端需要自己的兜底超时；callId 是后续 tool_end 的唯一配对键，不能省略或重复。
     *
     * @param callId   模型生成的工具调用 ID，用于与 tool_end 配对
     * @param toolName 工具名，与注册表中的 name 一致
     * @return type 为 tool_start 的事件
     */
    public static AgentEvent toolStart(String callId, String toolName) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("callId", callId);
        body.put("tool", toolName);
        return new AgentEvent(TYPE_TOOL_START, body);
    }

    /**
     * 构造工具执行结束事件，携带成败、错误码与耗时，供前端收尾 loading 并做链路观察。
     * <p><b>注意：</b>success 为 false 时 errorCode 才非空，为 true 时为 null，前端不得把 null 直接渲染；
     * 这里只暴露错误码而不暴露 errorMessage，避免把工具内部细节（如 SQL、内网地址）透出到浏览器。
     *
     * @param callId    与 tool_start 一致的调用 ID
     * @param toolName  工具名
     * @param success   工具是否成功执行
     * @param errorCode 失败时的工具错误码，成功时为 null
     * @param latencyMs 工具执行耗时（毫秒），不含排队与网络时间
     * @return type 为 tool_end 的事件
     */
    public static AgentEvent toolEnd(String callId, String toolName, boolean success, String errorCode, long latencyMs) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("callId", callId);
        body.put("tool", toolName);
        body.put("success", success);
        body.put("errorCode", errorCode);
        body.put("latencyMs", latencyMs);
        return new AgentEvent(TYPE_TOOL_END, body);
    }

    /**
     * 构造会话终态事件，告诉前端本次回答结束并带回消息 ID 与用量。
     * <p><b>注意：</b>usage 允许为 null（模型未返回用量时），此时按 0 填充而不是让前端自己判空；
     * 这里的 token 数是上游返回值，只用于展示与统计参考，不能作为计费凭证。一次流只能有一个 done，重复推送以首个为准。
     *
     * @param conversationId 会话 ID，新建会话时由服务端生成，必须回传以便前端切换上下文
     * @param messageId      本次生成的助手消息 ID，用于后续反馈、重试等操作
     * @param usage          token 用量，允许为 null，为 null 时字段填 0
     * @return type 为 done 的事件
     */
    public static AgentEvent done(String conversationId, String messageId, TokenUsage usage) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("conversationId", conversationId);
        body.put("messageId", messageId);
        body.put("promptTokens", usage == null ? 0 : usage.promptTokens());
        body.put("completionTokens", usage == null ? 0 : usage.completionTokens());
        return new AgentEvent(TYPE_DONE, body);
    }

    /**
     * 构造错误事件，用于在流已建立之后把可预期的失败告知前端。
     * <p><b>注意：</b>一旦 SSE 响应头已返回，状态码就无法再更改，错误只能通过本事件表达，
     * 所以 code 必须取 {@link com.myagent.common.ErrorCode} 的稳定字符串，前端按 code 分支；message 面向用户，禁止带堆栈或内网信息。
     *
     * @param code    业务错误码字符串，取值应与 ErrorCode.name() 一致
     * @param message 面向用户的错误提示，需已脱敏
     * @return type 为 error 的事件
     */
    public static AgentEvent error(String code, String message) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", code);
        body.put("message", message);
        return new AgentEvent(TYPE_ERROR, body);
    }
}
