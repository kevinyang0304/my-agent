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

    /**
     * 注入会话与消息仓储，以及新建会话时所需的模型名与时钟。
     * <p><b>注意：</b>modelProperties 只用于在新建会话时固化模型名，会话一旦创建就不再随配置变更，
     * 否则历史会话会被后续的模型切换污染；本类不加事务注解，事务边界固定在 service 用例方法上。
     *
     * @param conversationRepository 会话仓储
     * @param messageRepository      消息仓储
     * @param modelProperties        模型配置，提供新建会话默认使用的模型名
     * @param clock                  统一时钟，避免直接用系统时间导致测试不可控
     */
    public ConversationService(ConversationRepository conversationRepository,
                               MessageRepository messageRepository,
                               ModelProperties modelProperties,
                               Clock clock) {
        this.conversationRepository = conversationRepository;
        this.messageRepository = messageRepository;
        this.modelProperties = modelProperties;
        this.clock = clock;
    }

    /**
     * 新建一个处于活跃状态的会话，标题缺省为"新会话"。
     * <p><b>注意：</b>标题只做空白裁剪与前 200 字符截断，不剥离控制字符与换行，展示层需自行转义；
     * 这里不校验 userId 是否存在，身份校验由上层用例在其之前完成，绕过上层直接调用会写入孤儿会话。
     *
     * @param userId 会话归属用户 ID
     * @param title  会话标题，为空或空白时使用默认标题
     * @return 已落库的会话实体
     */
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

    /**
     * 分页列出当前用户的会话，按仓储实现的排序返回。
     * <p><b>注意：</b>page 与 size 的边界校验在 PageQuery 构造期完成，非法值直接抛参数异常而不会被纠偏，
     * 因此本方法不重复校验；count 与分页是两次独立查询，并发新增会话时 total 可能略大于实际可见页内条数。
     *
     * @param userId 会话归属用户 ID，作为强制过滤条件
     * @param page   页码，从 1 开始
     * @param size   每页条数
     * @return 当前页会话与总数
     */
    @Override
    public PageResult<Conversation> list(String userId, int page, int size) {
        PageQuery query = PageQuery.of(page, size);
        List<Conversation> items = conversationRepository.pageByUser(userId, query.size(), query.offset());
        long total = conversationRepository.countByUser(userId);
        return PageResult.of(items, total, query);
    }

    /**
     * 分页读取指定会话的消息列表，读取前强制校验会话归属。
     * <p><b>注意：</b>归属校验必须先于任何消息查询执行，否则会先向他人会话的仓储发出查询，
     * 即便最终没返回数据也构成了越权探测；这里不做消息内容脱敏，脱敏由展示层负责。
     *
     * @param userId         请求者用户 ID，用于归属校验
     * @param conversationId 目标会话 ID
     * @param page           页码，从 1 开始
     * @param size           每页条数
     * @return 当前页消息与总数
     * @throws BizException 会话不存在或不属于该用户时抛出 notFound
     */
    @Override
    public PageResult<Message> messages(String userId, String conversationId, int page, int size) {
        requireOwned(userId, conversationId);
        PageQuery query = PageQuery.of(page, size);
        List<Message> items = messageRepository.pageByConversation(conversationId, query.size(), query.offset());
        long total = messageRepository.countByConversation(conversationId);
        return PageResult.of(items, total, query);
    }

    /**
     * 将会话置为归档状态，归档后不再出现在活跃列表但仍可读取历史。
     * <p><b>注意：</b>归档是幂等操作，重复调用只会再次写入相同状态与新的时间戳；
     * 这里不校验当前状态，因此已归档会话的新时间戳会被刷新，若下游按更新时间排序需注意这点。
     *
     * @param userId         请求者用户 ID，用于归属校验
     * @param conversationId 目标会话 ID
     * @throws BizException 会话不存在或不属于该用户时抛出 notFound
     */
    @Override
    public void archive(String userId, String conversationId) {
        requireOwned(userId, conversationId);
        conversationRepository.updateStatus(conversationId, ConversationStatus.ARCHIVED, clock.instant());
    }

    /**
     * 校验会话存在且归属指定用户，不满足条件直接抛异常中断后续操作。
     * <p><b>注意：</b>必须用一条带 user_id 条件的查询完成校验，不能先查会话再在内存比对 userId，
     * 那样会多一次全量读取，且在日志里留下他人会话 ID；错误提示统一为"不存在或无权访问"，不区分两种情况。
     *
     * @param userId         请求者用户 ID
     * @param conversationId 目标会话 ID
     * @throws BizException 会话不存在或不属于该用户时抛出 notFound
     */
    private void requireOwned(String userId, String conversationId) {
        conversationRepository.findByIdAndUserId(conversationId, userId)
                .orElseThrow(() -> BizException.notFound("会话不存在或无权访问"));
    }
}
