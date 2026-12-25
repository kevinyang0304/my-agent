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

    /**
     * 注入短期记忆存储、持久层与窗口配置。
     * <p><b>注意：</b>MemoryStore 是带 TTL 的缓存侧实现，MessageRepository 是 MySQL 侧的兜底数据源，
     * 两侧数据会短暂不一致；读取顺序必须是「先缓存、缺失才回源」，反过来会让未落库的最新消息被旧数据覆盖。
     *
     * @param memoryStore       短期记忆存储端口，按会话维度保存窗口内消息
     * @param messageRepository 消息持久层，缓存缺失时用于回填上下文
     * @param properties        编排参数，提供 historyWindow 窗口大小
     */
    public MemoryManager(MemoryStore memoryStore, MessageRepository messageRepository, AgentProperties properties) {
        this.memoryStore = memoryStore;
        this.messageRepository = messageRepository;
        this.properties = properties;
    }

    /**
     * 读取指定会话的历史窗口，缓存未命中时从数据库回填并写回缓存。
     * <p><b>注意：</b>回填只保留 USER 与 ASSISTANT 两种角色，tool 消息不会被还原，
     * 因此重启后的上下文里看不到之前的工具调用细节，模型可能重复调用同一个工具；
     * 回填是逐条 append 而非批量写入，长会话会放大 Redis 往返开销，并发回源时还可能重复写，
     * 顺序一致性依赖 MemoryStore 实现按时间顺序读取的约定。
     *
     * @param conversationId 会话 ID，不能为 null
     * @return 按时间升序的历史消息列表，最多 historyWindow 条；缓存与库都为空时返回空列表
     */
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

    /**
     * 向短期记忆追加一条消息，供下一轮推理和后续窗口读取使用。
     * <p><b>注意：</b>这里只写缓存不写库，持久化由服务层另行负责，两者顺序颠倒会导致重启后上下文缺一段；
     * 写入会刷新会话 TTL，长会话因此不会过期，但也不会自动淘汰，窗口裁剪完全依赖实现层的容量控制。
     *
     * @param conversationId 会话 ID，不能为 null
     * @param message        要追加的消息，调用前应确保 role 合法且内容已过护栏
     */
    public void append(String conversationId, ModelMessage message) {
        memoryStore.append(conversationId, message);
    }

    /**
     * 清空指定会话的短期记忆，用于归档或显式重置上下文。
     * <p><b>注意：</b>只清缓存不清数据库，下一次 loadWindow 仍可能把库里的旧消息回填回来，
     * 出现「清空后又冒出历史」的现象；需要彻底重置必须同时处理持久化数据。
     * 对不存在的会话调用应保持幂等无副作用。
     *
     * @param conversationId 会话 ID，不能为 null
     */
    public void clear(String conversationId) {
        memoryStore.clear(conversationId);
    }

    /**
     * 把持久化的领域消息转换成模型协议消息，供缓存回填时复用。
     * <p><b>注意：</b>只识别 USER 与 ASSISTANT，其它角色会落到 assistant 分支，因此调用前必须已过滤，
     * 否则 system 或 tool 消息会被错误地降级成 assistant 并破坏对话结构；
     * 落库文本可能为 null，转换出的 content 同样可能为 null，下游拼装需容忍。
     *
     * @param message 持久化的消息实体，不能为 null
     * @return 只保留 role 与 content 的模型消息
     */
    private ModelMessage toModelMessage(Message message) {
        return message.role() == MessageRole.USER
                ? ModelMessage.user(message.content())
                : ModelMessage.assistant(message.content());
    }
}
