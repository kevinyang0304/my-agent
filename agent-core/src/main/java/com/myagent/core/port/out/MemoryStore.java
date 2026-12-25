package com.myagent.core.port.out;

import com.myagent.core.model.ModelMessage;

import java.util.List;

/**
 * 会话短期记忆存储。实现要求：按会话维度隔离、带过期时间、按时间顺序读取。
 */
public interface MemoryStore {

    /**
     * 按时间顺序读取会话最近的消息窗口。
     * <p><b>注意：</b>实现必须按会话隔离，拼 key 时不能让 conversationId 越界覆盖其它维度；
     * limit 指的是「最近 N 条」，但返回顺序仍须为时间升序，否则模型看到的是一段倒序对话。
     * 未命中时返回空列表而不是 null，调用方据此决定是否回源数据库。
     *
     * @param conversationId 会话 ID，不能为 null
     * @param limit          最多返回的消息条数，小于等于 0 时应返回空列表
     * @return 时间升序的消息列表；未命中时为空列表
     */
    List<ModelMessage> load(String conversationId, int limit);

    /**
     * 追加一条消息到会话窗口，并顺带刷新该会话的过期时间。
     * <p><b>注意：</b>实现必须做窗口裁剪（只保留最近 historyWindow 条），否则 key 会无限增长；
     * 写入失败不要静默吞掉，否则上下文会悄悄缺一段，表现为模型突然"失忆"且极难排查。
     *
     * @param conversationId 会话 ID，不能为 null
     * @param message        待追加的消息，序列化要能无损还原 role 与 content
     */
    void append(String conversationId, ModelMessage message);

    /**
     * 清空会话窗口，用于归档或重置上下文。
     * <p><b>注意：</b>实现必须幂等，key 不存在时不能报错；本方法只清缓存不清库，
     * 调用方若要彻底重置必须同时处理持久化数据，否则下次读取时历史会被重新回填。
     *
     * @param conversationId 会话 ID，不能为 null
     */
    void clear(String conversationId);
}
