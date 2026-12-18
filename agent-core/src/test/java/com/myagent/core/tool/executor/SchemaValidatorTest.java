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

    @Test
    @DisplayName("合法参数不产生错误")
    void shouldPassValidArguments() {
        assertThat(SchemaValidator.validate(SCHEMA, Map.of("name", "abc", "age", 18, "level", "low")))
                .isEmpty();
    }

    @Test
    @DisplayName("缺少必填参数被发现")
    void shouldDetectMissingRequired() {
        assertThat(SchemaValidator.validate(SCHEMA, Map.of("age", 18)))
                .anyMatch(message -> message.contains("name"));
    }

    @Test
    @DisplayName("类型、枚举、范围、长度与未知参数都能被发现")
    void shouldDetectAllConstraintViolations() {
        List<String> errors = SchemaValidator.validate(
                SCHEMA, Map.of("name", "abcd", "age", 200, "level", "middle", "extra", "x"));
        assertThat(errors).hasSize(4);
    }
}
