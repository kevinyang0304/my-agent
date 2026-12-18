package com.myagent.core.port.out;

import com.myagent.core.model.ModelMessage;

import java.util.List;

/**
 * 会话短期记忆存储。实现要求：按会话维度隔离、带过期时间、按时间顺序读取。
 */
public interface MemoryStore {

    List<ModelMessage> load(String conversationId, int limit);

    void append(String conversationId, ModelMessage message);

    void clear(String conversationId);
}
