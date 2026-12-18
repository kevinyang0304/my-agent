package com.myagent.domain.repository;

import com.myagent.domain.enums.ConversationStatus;
import com.myagent.domain.model.Conversation;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * 会话仓储。所有按用户维度的查询都必须在 SQL 中强制拼接 user_id 条件。
 */
public interface ConversationRepository {

    Optional<Conversation> findById(String id);

    Optional<Conversation> findByIdAndUserId(String id, String userId);

    List<Conversation> pageByUser(String userId, int limit, int offset);

    long countByUser(String userId);

    void insert(Conversation conversation);

    void touch(String id, Instant updatedAt);

    void rename(String id, String title, Instant updatedAt);

    void updateStatus(String id, ConversationStatus status, Instant updatedAt);
}
