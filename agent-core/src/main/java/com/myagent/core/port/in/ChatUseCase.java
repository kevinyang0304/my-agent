package com.myagent.core.port.in;

import com.myagent.core.model.AgentEvent;

import java.util.function.Consumer;

/**
 * 对话用例。流式事件通过消费者输出，调用方负责 SSE 封装。
 */
public interface ChatUseCase {

    void stream(ChatCommand command, Consumer<AgentEvent> eventConsumer);
}
