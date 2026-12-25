package com.myagent.core.tool.executor;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class SchemaValidatorTest {

    private static final Map<String, Object> SCHEMA = Map.of(
            "type", "object",
            "properties", Map.of(
                    "name", Map.of("type", "string", "maxLength", 3),
                    "age", Map.of("type", "integer", "minimum", 1, "maximum", 120),
                    "level", Map.of("type", "string", "enum", List.of("low", "high"))),
            "required", List.of("name"),
            "additionalProperties", false);

    /**
     * 验证全部约束都满足时不产生任何错误，确认校验器不会误报。
     */
    @Test
    @DisplayName("合法参数不产生错误")
    void shouldPassValidArguments() {
        assertThat(SchemaValidator.validate(SCHEMA, Map.of("name", "abc", "age", 18, "level", "low")))
                .isEmpty();
    }

    /**
     * 验证缺失必填参数会被报出，且错误文案里带出参数名供模型纠正。
     */
    @Test
    @DisplayName("缺少必填参数被发现")
    void shouldDetectMissingRequired() {
        assertThat(SchemaValidator.validate(SCHEMA, Map.of("age", 18)))
                .anyMatch(message -> message.contains("name"));
    }

    /**
     * 验证长度超限、数值越界、枚举不匹配与未知参数四类问题能被一次性全部报出。
     * <p><b>注意：</b>断言的是错误条数 4，说明校验器一次返回全部问题而不是只报第一个；
     * 新增约束校验时这个数字会变，需要同步调整，否则测试会误报失败。
     */
    @Test
    @DisplayName("类型、枚举、范围、长度与未知参数都能被发现")
    void shouldDetectAllConstraintViolations() {
        List<String> errors = SchemaValidator.validate(
                SCHEMA, Map.of("name", "abcd", "age", 200, "level", "middle", "extra", "x"));
        assertThat(errors).hasSize(4);
    }
}
