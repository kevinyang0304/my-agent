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

    public RedisMemoryStore(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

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

    @Override
    public void append(String conversationId, ModelMessage message) {
        String key = key(conversationId);
        redisTemplate.opsForList().rightPush(key, JsonUtils.toJson(message));
        redisTemplate.opsForList().trim(key, -HARD_LIMIT, -1);
        redisTemplate.expire(key, TTL);
    }

    @Override
    public void clear(String conversationId) {
        redisTemplate.delete(key(conversationId));
    }

    private String key(String conversationId) {
        return KEY_PREFIX + conversationId;
    }
}
