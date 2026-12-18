package com.myagent.domain.repository;

import com.myagent.domain.model.Message;

import java.util.List;

/**
 * 消息仓储。检索接口必须由实现方保证只返回当前用户可访问的数据。
 */
public interface MessageRepository {

    void insert(Message message);

    List<Message> pageByConversation(String conversationId, int limit, int offset);

    long countByConversation(String conversationId);

    List<Message> recentByConversation(String conversationId, int limit);

    List<Message> searchByUser(String userId, String keyword, int limit);
}
