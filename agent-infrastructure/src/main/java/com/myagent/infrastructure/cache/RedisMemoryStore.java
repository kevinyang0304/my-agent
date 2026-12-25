package com.myagent.infrastructure.cache;

import com.myagent.common.JsonUtils;
import com.myagent.core.model.ModelMessage;
import com.myagent.core.port.out.MemoryStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Redis 会话记忆实现。只保留窗口内的最近消息，硬上限防止内存无界增长。
 */
@Repository
public class RedisMemoryStore implements MemoryStore {

    private static final Logger log = LoggerFactory.getLogger(RedisMemoryStore.class);

    private static final String KEY_PREFIX = "agent:mem:";
    private static final Duration TTL = Duration.ofHours(24);
    private static final int HARD_LIMIT = 100;

    private final StringRedisTemplate redisTemplate;

    /**
     * 注入 Redis 字符串模板，作为 MemoryStore 端口的适配器实现。
     * <p><b>注意：</b>这里刻意不校验 redisTemplate 是否为 null，缺失时会在首次读写才以 NPE 暴露；
     * 本层只负责存储适配，不允许反向引入 agent-core 之外的框架约束来"兜底"。
     *
     * @param redisTemplate Spring 管理的 Redis 客户端，全程复用连接与连接池，不能在此自行创建
     */
    public RedisMemoryStore(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    /**
     * 从 Redis 列表尾部读取最近若干条消息，还原为模型可用的历史窗口。
     * <p><b>注意：</b>limit 会被悄悄夹到 [1, {@code HARD_LIMIT}] 区间，传入超过 100 的值不会报错而是
     * 静默返回更少的消息，上层若依赖"确实取到 N 条"做逻辑分支必须自己再判长度；
     * 单条结构反序列化失败只打 warn 跳过，历史会出现空洞但不会中断对话。
     *
     * @param conversationId 会话标识，由服务端生成并拼进 key
     * @param limit          期望读取的最近消息条数，实际取值被夹取到 1..100
     * @return 按写入顺序排列的消息列表；该会话无记录时返回空列表而非 null，调用方无需判空
     */
    @Override
    public List<ModelMessage> load(String conversationId, int limit) {
        int effectiveLimit = Math.max(1, Math.min(limit, HARD_LIMIT));
        List<String> raw = redisTemplate.opsForList().range(key(conversationId), -effectiveLimit, -1);
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        List<ModelMessage> messages = new ArrayList<>(raw.size());
        for (String item : raw) {
            try {
                messages.add(JsonUtils.fromJson(item, ModelMessage.class));
            } catch (RuntimeException e) {
                log.warn("会话记忆反序列化失败，已跳过该条 conversationId={}", conversationId);
            }
        }
        return messages;
    }

    /**
     * 追加一条消息到会话记忆尾部，同时裁剪窗口并刷新过期时间。
     * <p><b>注意：</b>rightPush、trim、expire 是三条独立命令而非 Lua 脚本，中途失败会留下
     * "无 TTL 的常驻 key"，因此每次写入都重设 TTL；TTL 采用滑动语义，只要会话持续活跃就永不过期，
     * 单会话最多 100 条，避免列表膨胀成大 key。
     *
     * @param conversationId 会话标识，不存在时自动创建对应列表
     * @param message        本轮要写入的模型消息，会被序列化为 JSON 后存储
     */
    @Override
    public void append(String conversationId, ModelMessage message) {
        String key = key(conversationId);
        redisTemplate.opsForList().rightPush(key, JsonUtils.toJson(message));
        redisTemplate.opsForList().trim(key, -HARD_LIMIT, -1);
        redisTemplate.expire(key, TTL);
    }

    /**
     * 清空指定会话的全部短期记忆，用于会话删除或主动重开上下文。
     * <p><b>注意：</b>这是物理删除且不可恢复，Redis 中的记忆与 MySQL 中的消息表并无事务关联，
     * 清理失败不会回滚数据库侧数据，两侧可能短暂不一致。
     *
     * @param conversationId 会话标识，不存在时删除为空操作
     */
    @Override
    public void clear(String conversationId) {
        redisTemplate.delete(key(conversationId));
    }

    /**
     * 拼接会话记忆在 Redis 中的完整 key。
     * <p><b>注意：</b>conversationId 原样拼入未做转义，必须保证它由服务端生成（如 ULID）；
     * 一旦把用户可控内容透传进来，可能拼出非预期 key 造成越权读写。
     *
     * @param conversationId 会话标识
     * @return 带固定前缀的 Redis key，形如 {@code agent:mem:<conversationId>}
     */
    private String key(String conversationId) {
        return KEY_PREFIX + conversationId;
    }
}
