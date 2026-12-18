package com.myagent.core.port.in;

import com.myagent.domain.model.Conversation;
import com.myagent.domain.model.Message;
import com.myagent.domain.value.PageResult;

/**
 * 会话用例。所有方法都必须携带 userId，实现层负责归属校验。
 */
public interface ConversationUseCase {

    Conversation create(String userId, String title);

    PageResult<Conversation> list(String userId, int page, int size);

    PageResult<Message> messages(String userId, String conversationId, int page, int size);

    void archive(String userId, String conversationId);
}
