package com.myagent.core.orchestration;

import com.myagent.core.config.AgentProperties;
import com.myagent.core.model.ModelMessage;
import com.myagent.core.port.out.MemoryStore;
import com.myagent.domain.enums.MessageRole;
import com.myagent.domain.model.Message;
import com.myagent.domain.repository.MessageRepository;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 短期记忆管理。Redis 侧只保留窗口内的消息，缓存缺失时从 MySQL 回填，避免重启后丢失上下文。
 */
@Component
public class MemoryManager {

    private final MemoryStore memoryStore;
    private final MessageRepository messageRepository;
    private final AgentProperties properties;

    public MemoryManager(MemoryStore memoryStore, MessageRepository messageRepository, AgentProperties properties) {
        this.memoryStore = memoryStore;
        this.messageRepository = messageRepository;
        this.properties = properties;
    }

    public List<ModelMessage> loadWindow(String conversationId) {
        List<ModelMessage> cached = memoryStore.load(conversationId, properties.historyWindow());
        if (!cached.isEmpty()) {
            return cached;
        }
        List<ModelMessage> fromDb = messageRepository
                .recentByConversation(conversationId, properties.historyWindow())
                .stream()
                .filter(message -> message.role() == MessageRole.USER || message.role() == MessageRole.ASSISTANT)
                .map(this::toModelMessage)
                .toList();
        fromDb.forEach(message -> memoryStore.append(conversationId, message));
        return fromDb;
    }

    public void append(String conversationId, ModelMessage message) {
        memoryStore.append(conversationId, message);
    }

    public void clear(String conversationId) {
        memoryStore.clear(conversationId);
    }

    private ModelMessage toModelMessage(Message message) {
        return message.role() == MessageRole.USER
                ? ModelMessage.user(message.content())
                : ModelMessage.assistant(message.content());
    }
}
