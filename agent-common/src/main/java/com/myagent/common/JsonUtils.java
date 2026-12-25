package com.myagent.common;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import java.util.Map;

/**
 * 全局 JSON 工具。统一序列化策略，避免各处 new ObjectMapper 导致行为不一致。
 */
public final class JsonUtils {

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .setSerializationInclusion(JsonInclude.Include.NON_NULL);

    /**
     * 私有构造器，禁止实例化。全局只暴露 {@link #MAPPER} 这一份配置好的 ObjectMapper。
     */
    private JsonUtils() {
    }

    /**
     * 获取全局共享的 ObjectMapper 实例。
     * <p><b>注意：</b>ObjectMapper 是线程安全的，可直接复用；但它是可变的，
     * 调用方绝不能对其调用 configure/setSerializationInclusion 等修改方法，否则会影响整个进程的序列化行为。
     *
     * @return 已完成 JavaTimeModule 注册与统一策略配置的全局 ObjectMapper
     */
    public static ObjectMapper mapper() {
        return MAPPER;
    }

    /**
     * 将对象序列化为 JSON 字符串。
     * <p><b>注意：</b>全局配置了 NON_NULL，null 字段不会出现在结果中，前端取不到该 key 而非取到 null；
     * 另外中文不会被转义成 \\uXXXX，可直接落库与展示。
     *
     * @param value 待序列化对象，允许为 null（此时返回字符串 "null"）
     * @return JSON 文本
     * @throws IllegalStateException 对象无法被序列化时抛出（如自引用导致的无限递归）
     */
    public static String toJson(Object value) {
        try {
            return MAPPER.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalStateException("JSON 序列化失败", e);
        }
    }

    /**
     * 将 JSON 字符串反序列化为指定类型。
     * <p><b>注意：</b>全局关闭了 FAIL_ON_UNKNOWN_PROPERTIES，多传字段不会报错，便于前后端松耦合演进；
     * 但也意味着字段名拼错时会被静默忽略成 null，排查问题时容易误判。泛型类型请勿用本方法（会擦除，需用 TypeReference）。
     *
     * @param json 待解析的 JSON 文本
     * @param type 目标类型的 Class 对象，不能为 null
     * @param <T>  目标类型
     * @return 解析后的对象；json 为 "null" 时返回 null
     * @throws IllegalArgumentException JSON 非法或结构与目标类型不匹配时抛出
     */
    public static <T> T fromJson(String json, Class<T> type) {
        try {
            return MAPPER.readValue(json, type);
        } catch (Exception e) {
            throw new IllegalArgumentException("JSON 解析失败", e);
        }
    }

    /**
     * 将 JSON 对象文本解析为 Map，常用于工具入参的通用解析。
     * <p><b>注意：</b>返回的 Map 是可变 LinkedHashMap，但空入参分支返回的是不可变的 {@code Map.of()}，
     * 调用方不要直接往里写数据，否则空入参会抛 UnsupportedOperationException。
     *
     * @param json 待解析的 JSON 对象文本，null 或空白时直接返回空 Map
     * @return 键值对 Map，解析失败时抛异常而非返回 null
     * @throws IllegalArgumentException 文本不是合法 JSON 或顶层不是对象时抛出
     */
    @SuppressWarnings("unchecked")
    public static Map<String, Object> toMap(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        try {
            return MAPPER.readValue(json, Map.class);
        } catch (Exception e) {
            throw new IllegalArgumentException("JSON 解析为 Map 失败", e);
        }
    }
}
