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

    /**
     * 按主键读取会话，不校验归属关系。
     * <p><b>注意：</b>这条路径绕开了 user_id 过滤，只能用于后台任务、审计等可信上下文；
     * 处理用户请求时必须改用 findByIdAndUserId，否则就是越权读取他人会话。
     *
     * @param id 会话 ID
     * @return 存在时返回会话，否则返回 Optional.empty()
     */
    Optional<Conversation> findById(String id);

    /**
     * 在归属约束下读取会话，是面向用户请求的唯一合法入口。
     * <p><b>注意：</b>"会话不存在"与"会话存在但不属于当前用户"都返回 Optional.empty()，
     * 调用方不要区分这两种情况，否则会变成探测他人会话是否存在的侧信道。
     *
     * @param id     会话 ID
     * @param userId 当前登录用户 ID，不能为 null
     * @return 命中且归属匹配时返回会话，否则返回 Optional.empty()
     */
    Optional<Conversation> findByIdAndUserId(String id, String userId);

    /**
     * 按用户维度分页列出会话，实现方需保证按 updatedAt 倒序的稳定排序。
     * <p><b>注意：</b>limit/offset 已由 PageQuery 校验后传入，这里不再做边界检查，直接传负数会被数据库拒绝；
     * 返回列表的顺序由实现方排序保证，不要依赖数据库的默认顺序。
     *
     * @param userId 用户 ID
     * @param limit  本页最大条数
     * @param offset 需要跳过的条数
     * @return 当前页会话列表，无数据时为空列表
     */
    List<Conversation> pageByUser(String userId, int limit, int offset);

    /**
     * 统计某个用户的会话总数，用于回填分页结果。
     * <p><b>注意：</b>它与 pageByUser 是两条独立 SQL，两者之间若有新会话写入，total 会和当前页内容对不上；
     * 列表展示可以容忍这种偏差，但不要拿它做对账或配额计算。
     *
     * @param userId 用户 ID
     * @return 会话总数，无数据时为 0
     */
    long countByUser(String userId);

    /**
     * 持久化一个新的会话。
     * <p><b>注意：</b>主键由领域层生成而非数据库自增，重复 ID 会直接撞约束抛异常；
     * 这里没有 save-or-update 语义，同一个会话不能被插入两次，重试逻辑必须先判断是否已落库。
     *
     * @param conversation 待插入的会话，各字段需完整，createdAt/updatedAt 不能为 null
     */
    void insert(Conversation conversation);

    /**
     * 只刷新会话的 updatedAt，用于"来了新消息"这类轻量活跃度更新。
     * <p><b>注意：</b>时间戳由调用方传入而不是用数据库 now()，多实例部署时会受各节点时钟偏差影响；
     * id 不存在时影响 0 行且不报错，需要确认会话存在必须先自行查询。
     *
     * @param id        会话 ID
     * @param updatedAt 新的更新时间
     */
    void touch(String id, Instant updatedAt);

    /**
     * 修改会话标题，同时把 updatedAt 推进到本次操作时间。
     * <p><b>注意：</b>标题的合法性（长度、空白串）必须由应用服务先校验，仓储不做任何清洗；
     * 该方法只以 id 为条件，不含归属校验，调用前必须先经 findByIdAndUserId 完成鉴权。
     *
     * @param id        会话 ID
     * @param title     新标题
     * @param updatedAt 新的更新时间
     */
    void rename(String id, String title, Instant updatedAt);

    /**
     * 切换会话状态，用于归档与恢复，替代物理删除以保留审计价值。
     * <p><b>注意：</b>仓储不做前置状态校验，把 ACTIVE 再置成 ACTIVE 是幂等的；
     * 恢复会话前要确认列表查询默认会过滤掉 ARCHIVED，否则归档数据仍会出现在用户视野里。
     *
     * @param id        会话 ID
     * @param status    目标状态
     * @param updatedAt 新的更新时间
     */
    void updateStatus(String id, ConversationStatus status, Instant updatedAt);
}
