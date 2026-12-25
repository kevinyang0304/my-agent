package com.myagent.core.port.in;

import com.myagent.domain.model.Conversation;
import com.myagent.domain.model.Message;
import com.myagent.domain.value.PageResult;

/**
 * 会话用例。所有方法都必须携带 userId，实现层负责归属校验。
 */
public interface ConversationUseCase {

    /**
     * 新建一个会话并落库，是「开新对话」的入口。
     * <p><b>注意：</b>创建时会话的模型名被固化下来，之后切换全局模型配置不会影响历史会话；
     * 实现不校验 userId 是否存在，身份必须由接口层从 token 解析后传入，直接透传前端参数会写入孤儿会话。
     *
     * @param userId 会话归属用户 ID，来自认证上下文
     * @param title  会话标题，为空或空白时由实现填默认标题
     * @return 已落库的会话实体，含服务端生成的 ID 与时间戳
     */
    Conversation create(String userId, String title);

    /**
     * 分页列出该用户的会话，供侧边栏历史列表使用。
     * <p><b>注意：</b>page 从 1 开始、size 有上限，越界值由分页对象构造期直接拒绝而不是静默纠偏，
     * 实现不要自行修正非法参数；total 与当页数据是两次查询，并发新增时会略大于实际可见条数，前端不能用 total 推断页内数量。
     *
     * @param userId 会话归属用户 ID，作为强制过滤条件
     * @param page   页码，从 1 开始
     * @param size   每页条数
     * @return 当前页会话与总数
     */
    PageResult<Conversation> list(String userId, int page, int size);

    /**
     * 分页读取指定会话的消息，用于打开历史对话时回显。
     * <p><b>注意：</b>实现必须先校验会话归属再查消息，顺序颠倒会构成越权探测（即使最终没返回数据）；
     * 消息内容不做脱敏，展示层需自行转义；分页顺序由仓储实现决定，前端不能假设一定是升序。
     *
     * @param userId         请求者用户 ID，用于归属校验
     * @param conversationId 目标会话 ID
     * @param page           页码，从 1 开始
     * @param size           每页条数
     * @return 当前页消息与总数
     * @throws com.myagent.common.BizException 会话不存在或不属于该用户时抛出，错误码 NOT_FOUND
     */
    PageResult<Message> messages(String userId, String conversationId, int page, int size);

    /**
     * 将会话归档，使其从活跃列表消失但历史仍可读取。
     * <p><b>注意：</b>归档必须幂等，重复调用不应报错；实现会刷新更新时间，若列表按更新时间排序会出现会话跳位。
     * 归档只改状态不清短期记忆，缓存 TTL 到期前旧上下文仍可能被读到。
     *
     * @param userId         请求者用户 ID，用于归属校验
     * @param conversationId 目标会话 ID
     * @throws com.myagent.common.BizException 会话不存在或不属于该用户时抛出，错误码 NOT_FOUND
     */
    void archive(String userId, String conversationId);
}
