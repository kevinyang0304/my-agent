package com.myagent.domain.repository;

import com.myagent.domain.model.Message;

import java.util.List;

/**
 * 消息仓储。检索接口必须由实现方保证只返回当前用户可访问的数据。
 */
public interface MessageRepository {

    /**
     * 写入一条消息，是会话历史落库的唯一入口。
     * <p><b>注意：</b>tokenCount 与 compressed 由调用方在写入前算好，仓储不回算也不校验；
     * 同一会话的消息若分散在不同事务里写入，createdAt 可能出现非单调，而窗口裁剪正是按它排序的。
     *
     * @param message 待写入的消息，id 与 conversationId 不能为 null
     */
    void insert(Message message);

    /**
     * 按会话正序分页读取历史消息，用于导出或全量浏览。
     * <p><b>注意：</b>该方法只按 conversationId 过滤，本身不含 user_id 约束，调用前必须确认会话归属；
     * 组装模型上下文不要用它，应走 recentByConversation。
     *
     * @param conversationId 会话 ID
     * @param limit          本页最大条数
     * @param offset         需要跳过的条数
     * @return 按 createdAt 升序排列的消息列表，无数据时为空列表
     */
    List<Message> pageByConversation(String conversationId, int limit, int offset);

    /**
     * 统计会话内的消息总数，用于分页回填。
     * <p><b>注意：</b>大会话上的 COUNT 代价不低，不要在每轮对话里都调用；
     * 它与 pageByConversation 不是同一条 SQL，并发写入时总数与当页内容可能对不上。
     *
     * @param conversationId 会话 ID
     * @return 消息总数，无数据时为 0
     */
    long countByConversation(String conversationId);

    /**
     * 取最近 N 条消息并以时间正序返回，供组装模型上下文的滑动窗口使用。
     * <p><b>注意：</b>实现是"先取尾部再升序"，返回顺序就是可直接拼进 prompt 的顺序，不要再去反转；
     * 只按条数截断不保证不超上下文，token 预算必须由上层另行控制。
     *
     * @param conversationId 会话 ID
     * @param limit          取最近多少条，需为正数
     * @return 按 createdAt 升序排列的最近消息，无数据时为空列表
     */
    List<Message> recentByConversation(String conversationId, int limit);

    /**
     * 在当前用户可访问的会话范围内按关键字模糊搜索消息内容。
     * <p><b>注意：</b>实现方必须通过 JOIN 会话表限定 user_id 并参数化绑定关键字，不能把关键字拼进 SQL；
     * 搜索只命中 USER 与 ASSISTANT 角色，SYSTEM 提示词和 TOOL 结果不会出现在结果中。
     *
     * @param userId  用户 ID，用于收敛可搜索的会话范围
     * @param keyword 搜索关键字，是否区分大小写取决于数据库排序规则
     * @param limit   最多返回条数
     * @return 命中的消息列表，按时间倒序，无命中时为空列表
     */
    List<Message> searchByUser(String userId, String keyword, int limit);
}
