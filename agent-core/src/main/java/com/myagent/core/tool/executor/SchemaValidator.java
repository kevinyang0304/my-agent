package com.myagent.core.tool.executor;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 轻量 JSON Schema 校验器。支持 object 类型的 properties/required/additionalProperties，
 * 以及 string/integer/number/boolean/array/object 类型、enum 与常见边界约束。
 * 不追求完整规范覆盖，目标是零依赖地把模型给的参数挡住。
 */
public final class SchemaValidator {

    private SchemaValidator() {
    }

    public static List<String> validate(Map<String, Object> schema, Map<String, Object> args) {
        List<String> errors = new ArrayList<>();
        if (schema == null || args == null) {
            return errors;
        }

        Object required = schema.get("required");
        if (required instanceof List<?> list) {
            for (Object item : list) {
                String key = String.valueOf(item);
                if (args.get(key) == null) {
                    errors.add("缺少必填参数: " + key);
                }
            }
        }

        Object properties = schema.get("properties");
        if (properties instanceof Map<?, ?> props) {
            for (Map.Entry<?, ?> entry : props.entrySet()) {
                String name = String.valueOf(entry.getKey());
                Object value = args.get(name);
                if (value == null) {
                    continue;
                }
                if (entry.getValue() instanceof Map<?, ?> propSchema) {
                    validateValue(name, cast(propSchema), value, errors);
                }
            }
        }

        if (Boolean.FALSE.equals(schema.get("additionalProperties")) && properties instanceof Map<?, ?> props) {
            for (String key : args.keySet()) {
                if (!props.containsKey(key)) {
                    errors.add("不支持的参数: " + key);
                }
            }
        }
        return errors;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> cast(Map<?, ?> map) {
        return (Map<String, Object>) map;
    }

    private static void validateValue(String name, Map<String, Object> schema, Object value, List<String> errors) {
        Object type = schema.get("type");
        if (type instanceof String expected && !matchesType(expected, value)) {
            errors.add("参数 " + name + " 类型应为 " + expected);
            return;
        }

        Object enumValues = schema.get("enum");
        if (enumValues instanceof List<?> list && !list.isEmpty()) {
            boolean hit = list.stream()
                    .anyMatch(candidate -> Objects.equals(String.valueOf(candidate), String.valueOf(value)));
            if (!hit) {
                errors.add("参数 " + name + " 取值必须是 " + list);
            }
        }

        if (value instanceof Number number) {
            BigDecimal actual = new BigDecimal(number.toString());
            Object minimum = schema.get("minimum");
            Object maximum = schema.get("maximum");
            if (minimum instanceof Number min && actual.compareTo(new BigDecimal(min.toString())) < 0) {
                errors.add("参数 " + name + " 不能小于 " + min);
            }
            if (maximum instanceof Number max && actual.compareTo(new BigDecimal(max.toString())) > 0) {
                errors.add("参数 " + name + " 不能大于 " + max);
            }
        }

        if (value instanceof String text) {
            Object minLength = schema.get("minLength");
            Object maxLength = schema.get("maxLength");
            if (minLength instanceof Number min && text.length() < min.intValue()) {
                errors.add("参数 " + name + " 长度不能小于 " + min);
            }
            if (maxLength instanceof Number max && text.length() > max.intValue()) {
                errors.add("参数 " + name + " 长度不能超过 " + max);
            }
        }

        if (value instanceof List<?> array) {
            Object maxItems = schema.get("maxItems");
            Object minItems = schema.get("minItems");
            if (maxItems instanceof Number max && array.size() > max.intValue()) {
                errors.add("参数 " + name + " 元素个数不能超过 " + max);
            }
            if (minItems instanceof Number min && array.size() < min.intValue()) {
                errors.add("参数 " + name + " 元素个数不能少于 " + min);
            }
        }
    }

    private static boolean matchesType(String expected, Object value) {
        return switch (expected) {
            case "string" -> value instanceof String;
            case "boolean" -> value instanceof Boolean;
            case "array" -> value instanceof List;
            case "object" -> value instanceof Map;
            case "number" -> value instanceof Number;
            case "integer" -> value instanceof Number number
                    && number.doubleValue() == Math.rint(number.doubleValue());
            default -> true;
        };
    }
}
