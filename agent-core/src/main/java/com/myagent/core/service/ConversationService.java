package com.myagent.core.service;

import com.myagent.common.BizException;
import com.myagent.common.Ids;
import com.myagent.common.TextUtils;
import com.myagent.core.config.ModelProperties;
import com.myagent.core.port.in.ConversationUseCase;
import com.myagent.domain.enums.ConversationStatus;
import com.myagent.domain.model.Conversation;
import com.myagent.domain.model.Message;
import com.myagent.domain.repository.ConversationRepository;
import com.myagent.domain.repository.MessageRepository;
import com.myagent.domain.value.PageQuery;
import com.myagent.domain.value.PageResult;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

/**
 * 会话用例实现。所有读操作都强制校验归属，避免越权访问他人会话。
 */
@Service
public class ConversationService implements ConversationUseCase {

    private final ConversationRepository conversationRepository;
    private final MessageRepository messageRepository;
    private final ModelProperties modelProperties;
    private final Clock clock;

    public ConversationService(ConversationRepository conversationRepository,
                               MessageRepository messageRepository,
                               ModelProperties modelProperties,
                               Clock clock) {
        this.conversationRepository = conversationRepository;
        this.messageRepository = messageRepository;
        this.modelProperties = modelProperties;
        this.clock = clock;
    }

    @Override
    public Conversation create(String userId, String title) {
        Instant now = clock.instant();
        String finalTitle = TextUtils.hasText(title) ? TextUtils.truncate(title.strip(), 200) : "新会话";
        Conversation conversation = new Conversation(
                Ids.newId(),
                userId,
                finalTitle,
                modelProperties.model(),
                ConversationStatus.ACTIVE,
                now,
                now);
        conversationRepository.insert(conversation);
        return conversation;
    }

    @Override
    public PageResult<Conversation> list(String userId, int page, int size) {
        PageQuery query = PageQuery.of(page, size);
        List<Conversation> items = conversationRepository.pageByUser(userId, query.size(), query.offset());
        long total = conversationRepository.countByUser(userId);
        return PageResult.of(items, total, query);
    }

    @Override
    public PageResult<Message> messages(String userId, String conversationId, int page, int size) {
        requireOwned(userId, conversationId);
        PageQuery query = PageQuery.of(page, size);
        List<Message> items = messageRepository.pageByConversation(conversationId, query.size(), query.offset());
        long total = messageRepository.countByConversation(conversationId);
        return PageResult.of(items, total, query);
    }

    @Override
    public void archive(String userId, String conversationId) {
        requireOwned(userId, conversationId);
        conversationRepository.updateStatus(conversationId, ConversationStatus.ARCHIVED, clock.instant());
    }

    private void requireOwned(String userId, String conversationId) {
        conversationRepository.findByIdAndUserId(conversationId, userId)
                .orElseThrow(() -> BizException.notFound("会话不存在或无权访问"));
    }
}
