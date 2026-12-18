package com.myagent.core.service;

import com.myagent.common.BizException;
import com.myagent.common.ErrorCode;
import com.myagent.common.Ids;
import com.myagent.common.TextUtils;
import com.myagent.common.TokenEstimator;
import com.myagent.core.config.AgentProperties;
import com.myagent.core.config.ModelProperties;
import com.myagent.core.model.AgentEvent;
import com.myagent.core.model.ModelMessage;
import com.myagent.core.model.ModelRequest;
import com.myagent.core.orchestration.AgentLoop;
import com.myagent.core.orchestration.AgentLoopResult;
import com.myagent.core.orchestration.Guardrail;
import com.myagent.core.orchestration.MemoryManager;
import com.myagent.core.orchestration.PromptAssembler;
import com.myagent.core.port.in.ChatCommand;
import com.myagent.core.port.in.ChatUseCase;
import com.myagent.core.port.out.RateLimiter;
import com.myagent.core.tool.registry.ToolRegistry;
import com.myagent.core.tool.spi.ToolContext;
import com.myagent.domain.enums.ConversationStatus;
import com.myagent.domain.enums.MessageRole;
import com.myagent.domain.enums.UserStatus;
import com.myagent.domain.model.Conversation;
import com.myagent.domain.model.Message;
import com.myagent.domain.model.UsageDaily;
import com.myagent.domain.model.UserAccount;
import com.myagent.domain.repository.ConversationRepository;
import com.myagent.domain.repository.MessageRepository;
import com.myagent.domain.repository.UsageRepository;
import com.myagent.domain.repository.UserRepository;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.function.Consumer;

/**
 * 对话用例实现。职责：身份与配额校验、会话解析、消息落库、记忆维护、驱动 Agent 循环、用量结算。
 * 注意：模型调用是长 IO，本方法必须在异步线程中执行，禁止占用 Web 容器线程。
 */
@Service
public class ChatApplicationService implements ChatUseCase {

    private final UserRepository userRepository;
    private final ConversationRepository conversationRepository;
    private final MessageRepository messageRepository;
    private final UsageRepository usageRepository;
    private final MemoryManager memoryManager;
    private final PromptAssembler promptAssembler;
    private final AgentLoop agentLoop;
    private final ToolRegistry toolRegistry;
    private final Guardrail guardrail;
    private final RateLimiter rateLimiter;
    private final AgentProperties properties;
    private final ModelProperties modelProperties;
    private final Clock clock;

    public ChatApplicationService(UserRepository userRepository,
                                  ConversationRepository conversationRepository,
                                  MessageRepository messageRepository,
                                  UsageRepository usageRepository,
                                  MemoryManager memoryManager,
                                  PromptAssembler promptAssembler,
                                  AgentLoop agentLoop,
                                  ToolRegistry toolRegistry,
                                  Guardrail guardrail,
                                  RateLimiter rateLimiter,
                                  AgentProperties properties,
                                  ModelProperties modelProperties,
                                  Clock clock) {
        this.userRepository = userRepository;
        this.conversationRepository = conversationRepository;
        this.messageRepository = messageRepository;
        this.usageRepository = usageRepository;
        this.memoryManager = memoryManager;
        this.promptAssembler = promptAssembler;
        this.agentLoop = agentLoop;
        this.toolRegistry = toolRegistry;
        this.guardrail = guardrail;
        this.rateLimiter = rateLimiter;
        this.properties = properties;
        this.modelProperties = modelProperties;
        this.clock = clock;
    }

    @Override
    public void stream(ChatCommand command, Consumer<AgentEvent> events) {
        guardrail.checkInput(command.content());
        UserAccount user = userRepository.findById(command.userId())
                .orElseThrow(() -> BizException.unauthorized("用户不存在"));
        if (user.status() == UserStatus.DISABLED) {
            throw BizException.forbidden("账号已被禁用");
        }
        acquireRateLimit(command.userId());
        checkQuota(user);

        Instant now = clock.instant();
        Conversation conversation = resolveConversation(command, now);
        persistUserMessage(conversation, command.content(), now);

        List<ModelMessage> history = memoryManager.loadWindow(conversation.id());
        ModelRequest request = promptAssembler.assemble(conversation, history, toolRegistry.enabledDescriptors());
        ToolContext toolContext = new ToolContext(
                command.userId(),
                conversation.id(),
                traceId(),
                now.plusMillis(properties.totalTimeoutMs()),
                false,
                "zh-CN");

        AgentLoopResult result = agentLoop.run(request, toolContext, events);
        Message assistantMessage = persistAssistantMessage(conversation, result.answer());
        settleUsage(command.userId(), result, conversation);
        events.accept(AgentEvent.done(conversation.id(), assistantMessage.id(), result.usage()));
    }

    private void acquireRateLimit(String userId) {
        boolean allowed = rateLimiter.tryAcquire(
                "chat:rate:" + userId, properties.userRequestLimitPerMinute(), Duration.ofMinutes(1));
        if (!allowed) {
            throw BizException.rateLimited("请求过于频繁，请稍后再试");
        }
    }

    private void checkQuota(UserAccount user) {
        LocalDate today = LocalDate.now(clock);
        long used = usageRepository.find(user.id(), today).map(UsageDaily::totalTokens).orElse(0L);
        if (used >= user.dailyTokenQuota()) {
            throw new BizException(ErrorCode.QUOTA_EXCEEDED, "今日 token 配额已用尽，请明日再试");
        }
    }

    private Conversation resolveConversation(ChatCommand command, Instant now) {
        if (TextUtils.hasText(command.conversationId())) {
            return conversationRepository.findByIdAndUserId(command.conversationId(), command.userId())
                    .orElseThrow(() -> BizException.notFound("会话不存在或无权访问"));
        }
        String title = TextUtils.truncate(command.content().strip(), 30);
        Conversation conversation = new Conversation(
                Ids.newId(),
                command.userId(),
                title,
                modelProperties.model(),
                ConversationStatus.ACTIVE,
                now,
                now);
        conversationRepository.insert(conversation);
        return conversation;
    }

    private void persistUserMessage(Conversation conversation, String content, Instant now) {
        Message message = new Message(
                Ids.newId(),
                conversation.id(),
                MessageRole.USER,
                content,
                TokenEstimator.estimate(content),
                false,
                now);
        messageRepository.insert(message);
        memoryManager.append(conversation.id(), ModelMessage.user(content));
    }

    private Message persistAssistantMessage(Conversation conversation, String answer) {
        Message message = new Message(
                Ids.newId(),
                conversation.id(),
                MessageRole.ASSISTANT,
                answer,
                TokenEstimator.estimate(answer),
                false,
                clock.instant());
        messageRepository.insert(message);
        if (!answer.isBlank()) {
            memoryManager.append(conversation.id(), ModelMessage.assistant(answer));
        }
        return message;
    }

    private void settleUsage(String userId, AgentLoopResult result, Conversation conversation) {
        usageRepository.increment(
                userId,
                LocalDate.now(clock),
                1,
                result.usage().promptTokens(),
                result.usage().completionTokens(),
                clock.instant());
        conversationRepository.touch(conversation.id(), clock.instant());
    }

    private String traceId() {
        String traceId = MDC.get("traceId");
        return traceId == null ? "unknown" : traceId;
    }
}
