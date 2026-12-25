package com.myagent.core.service;

import com.myagent.common.*;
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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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

    private static final Logger log = LoggerFactory.getLogger(ChatApplicationService.class);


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

    /**
     * 注入对话用例的全部协作者，让本类只负责编排而不关心具体实现。
     * <p><b>注意：</b>Clock 必须由容器注入，禁止在方法内调用 LocalDate.now()，否则用量按日聚合与超时判定在测试中不可复现；
     * 本类不加事务注解：事务边界固定在 service 的用例方法上按需最小化，Controller 与 Repository 一律不加，
     * 一旦把长 IO 的模型调用包进事务，数据库连接会被长时间占住。
     *
     * @param userRepository         用户仓储，用于身份与账号状态校验
     * @param conversationRepository 会话仓储，用于解析/创建会话并刷新活跃时间
     * @param messageRepository      消息仓储，用于用户消息与助手消息落库
     * @param usageRepository        用量仓储，用于配额校验与用量结算
     * @param memoryManager          记忆管理器，维护模型侧上下文窗口
     * @param promptAssembler        提示词装配器，拼装系统提示与工具描述
     * @param agentLoop              Agent 循环，驱动多轮模型调用与工具执行
     * @param toolRegistry           工具注册表，提供本次请求可见的工具描述符
     * @param guardrail              输入输出护栏，拦截违规内容
     * @param rateLimiter            限流器，按用户维度控制请求频率
     * @param properties             Agent 行为参数，含总超时与结果 token 预算
     * @param modelProperties        模型参数，提供新建会话使用的模型名
     * @param clock                  统一时钟，所有时间戳的唯一来源
     */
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

    /**
     * 执行一次完整的对话回合：护栏校验 → 身份与配额校验 → 解析会话 → 用户消息落库 → 驱动 Agent 循环 → 助手消息落库 → 用量结算。
     * <p><b>注意：</b>本方法既有模型流式调用又有工具执行，属于长 IO，必须在异步线程中运行，禁止占用 Web 容器线程；
     * 护栏与限流置于任何持久化之前，一旦抛异常不会留下脏会话，调整顺序会破坏这一保证。
     *
     * @param command 对话命令，携带 userId、可选的 conversationId 与用户原文
     * @param events  事件消费者，把增量文本、工具起止与 done 事件推给上层（通常是 SSE 通道）
     * @throws BizException 用户不存在或已禁用、限流命中、配额耗尽、会话越权时抛出，错误码由异常自身携带
     */
    @Override
    public void stream(ChatCommand command, Consumer<AgentEvent> events) {
        guardrail.checkInput(command.content());
        UserAccount user = userRepository.findById(command.userId())
                .orElseThrow(() -> BizException.unauthorized("用户不存在"));
        if (user.status() == UserStatus.DISABLED) {
            throw BizException.forbidden("账号已被禁用");
        }
        // 限流
        acquireRateLimit(command.userId());
        // 校验额度
        checkQuota(user);

        Instant now = clock.instant();
        Conversation conversation = resolveConversation(command, now);
        persistUserMessage(conversation, command.content(), now);

        List<ModelMessage> history = memoryManager.loadWindow(conversation.id());
        ModelRequest request = promptAssembler.assemble(conversation, history, toolRegistry.enabledDescriptors());
        log.info("ModelRequest: " + JsonUtils.toJson(request));
        ToolContext toolContext = new ToolContext(
                command.userId(),
                conversation.id(),
                traceId(),
                now.plusMillis(properties.totalTimeoutMs()),
                false,
                "zh-CN");

        AgentLoopResult result = agentLoop.run(request, toolContext, events);
        log.info("AgentLoopResult: " + JsonUtils.toJson(result));
        Message assistantMessage = persistAssistantMessage(conversation, result.answer());
        settleUsage(command.userId(), result, conversation);
        events.accept(AgentEvent.done(conversation.id(), assistantMessage.id(), result.usage()));
    }

    /**
     * 按用户维度占用一个限流名额，窗口固定 1 分钟。
     * <p><b>注意：</b>限流键必须保留 "chat:rate:" 前缀，避免与工具调用的限流键混用；
     * 这里抛限流专用错误码而不是 forbidden，上层据此映射 429，客户端重试才有意义。
     *
     * @param userId 当前用户 ID，作为限流桶标识
     * @throws BizException 名额耗尽时抛出，错误码为限流专用码
     */
    private void acquireRateLimit(String userId) {
        boolean allowed = rateLimiter.tryAcquire(
                "chat:rate:" + userId, properties.userRequestLimitPerMinute(), Duration.ofMinutes(1));
        if (!allowed) {
            throw BizException.rateLimited("请求过于频繁，请稍后再试");
        }
    }

    /**
     * 校验用户当日剩余 token 配额，已用尽则拒绝本次对话。
     * <p><b>注意：</b>这是"先检查后消费"，并发请求可能同时通过检查，配额只是软约束而非硬扣减；
     * 统计日期必须取自注入的 Clock，用 LocalDate.now() 会在跨时区部署时把统计日算错。
     *
     * @param user 已完成状态校验的用户账号，需携带 dailyTokenQuota
     * @throws BizException 当日已用 token 大于等于配额时抛出 QUOTA_EXCEEDED
     */
    private void checkQuota(UserAccount user) {
        LocalDate today = LocalDate.now(clock);
        long used = usageRepository.find(user.id(), today).map(UsageDaily::totalTokens).orElse(0L);
        if (used >= user.dailyTokenQuota()) {
            throw new BizException(ErrorCode.QUOTA_EXCEEDED, "今日 token 配额已用尽，请明日再试");
        }
    }

    /**
     * 解析本次对话所属会话：指定了 ID 就按归属校验后复用，未指定则新建并落库。
     * <p><b>注意：</b>必须用 findByIdAndUserId 而不是先按 ID 查再比对 userId，
     * 否则"无权限"与"不存在"会给出不同响应，等于泄露他人会话是否存在；
     * 新会话标题取用户原文前 30 字符，超长截断但不清洗换行，展示层需自行处理。
     *
     * @param command 对话命令，conversationId 为空表示开启新会话
     * @param now     本次请求统一使用的时间戳，同时作为创建时间与更新时间
     * @return 归属校验通过的既有会话，或已落库的新会话
     * @throws BizException 会话存在但不属于当前用户时抛出 notFound
     */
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

    /**
     * 持久化用户消息并同步追加进模型记忆窗口，保证下一轮提示词能看到本次提问。
     * <p><b>注意：</b>落库与记忆追加必须成对出现，只做一半会让下一轮上下文缺失；
     * 这里的 token 数是估算值，与模型返回的真实 usage 有偏差，仅可用于展示与预算评估，不能用于结算。
     *
     * @param conversation 消息所属会话
     * @param content      用户原始输入，已通过护栏校验
     * @param now          消息创建时间
     */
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

    /**
     * 持久化助手最终答案并追加进模型记忆窗口。
     * <p><b>注意：</b>空答案不写入记忆，避免模型在后续轮次模仿"返回空串"，但消息本身仍然落库，
     * 因此消息条数会大于记忆条数，统计时不要拿记忆窗口长度当消息数。
     *
     * @param conversation 消息所属会话
     * @param answer       模型给出的最终答案，可能为空串
     * @return 已落库的助手消息，供上层回传消息 ID
     */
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

    /**
     * 结算本轮用量并刷新会话活跃时间。
     * <p><b>注意：</b>调用次数固定累加 1，而不是按工具执行轮次累加，一次对话只记一次；
     * 写入失败会让配额校验偏松，因此这里不吞异常，交由调用方决定是否重试。
     *
     * @param userId       用量归属用户
     * @param result       Agent 循环结果，携带本轮真实 token 用量
     * @param conversation 需要刷新活跃时间的会话
     */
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

    /**
     * 从 MDC 取出当前链路 ID，写入工具上下文用于串联审计日志。
     * <p><b>注意：</b>MDC 未初始化时返回固定串 "unknown"，绝不能让 null 流进 ToolContext，
     * 否则审计记录出现空 traceId，工具调用与请求将无法关联排查。
     *
     * @return 当前线程 MDC 中的 traceId；缺失时返回 "unknown"
     */
    private String traceId() {
        String traceId = MDC.get("traceId");
        return traceId == null ? "unknown" : traceId;
    }
}
