package com.myagent.core.model;

import com.myagent.domain.value.TokenUsage;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 推送给客户端的 Agent 事件。type 与 SSE 事件名一致，payload 为结构化数据。
 */
public record AgentEvent(String type, Map<String, Object> payload) {

    public static final String TYPE_TEXT = "text";
    public static final String TYPE_TOOL_START = "tool_start";
    public static final String TYPE_TOOL_END = "tool_end";
    public static final String TYPE_DONE = "done";
    public static final String TYPE_ERROR = "error";

    public static AgentEvent text(String delta) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("delta", delta);
        return new AgentEvent(TYPE_TEXT, body);
    }

    public static AgentEvent toolStart(String callId, String toolName) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("callId", callId);
        body.put("tool", toolName);
        return new AgentEvent(TYPE_TOOL_START, body);
    }

    public static AgentEvent toolEnd(String callId, String toolName, boolean success, String errorCode, long latencyMs) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("callId", callId);
        body.put("tool", toolName);
        body.put("success", success);
        body.put("errorCode", errorCode);
        body.put("latencyMs", latencyMs);
        return new AgentEvent(TYPE_TOOL_END, body);
    }

    public static AgentEvent done(String conversationId, String messageId, TokenUsage usage) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("conversationId", conversationId);
        body.put("messageId", messageId);
        body.put("promptTokens", usage == null ? 0 : usage.promptTokens());
        body.put("completionTokens", usage == null ? 0 : usage.completionTokens());
        return new AgentEvent(TYPE_DONE, body);
    }

    public static AgentEvent error(String code, String message) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", code);
        body.put("message", message);
        return new AgentEvent(TYPE_ERROR, body);
    }
}
