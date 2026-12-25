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

    /**
     * 私有构造，确保工具类只以静态方法方式被使用。
     * <p><b>注意：</b>校验器本身不持有任何状态，所有状态都在入参与局部变量里，这样才可被多个虚拟线程并发调用；
     * 若将来为了缓存引入实例字段，必须改成线程安全实现，否则会串校验结果。
     */
    private SchemaValidator() {
    }

    /**
     * 校验模型给的参数是否满足工具声明的 Schema，返回全部问题而不是遇到第一个就返回。
     * <p><b>注意：</b>schema 或 args 为 null 时直接返回空列表，即"不校验"——这是刻意的 fail-open，
     * 因为 schema 为 null 说明工具本身配置有误，由注册期拦截，运行期不该再把所有调用打成参数错误；
     * 只校验顶层 properties，嵌套对象的内部约束不会被检查，依赖嵌套校验的工具需自行补齐；
     * 非 object 类型（如 array 根）同样不会深入校验。
     *
     * @param schema 工具描述符里的 parameterSchema，允许为 null
     * @param args   已解析成 Map 的模型参数，允许为 null
     * @return 人类可读的错误列表，为空表示通过；错误文本会直接回填给模型
     */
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

    /**
     * 把通配类型的 schema 片段收敛成 String 键的 Map，避免每处都写强制转换。
     * <p><b>注意：</b>这是未检查的类型转换，不做防御性拷贝也不校验键的真实类型，
     * 若外部传入非 String 键的 Map 会在后续 get 时静默取不到值；schema 应来自工具内不可变的常量，不要传入运行时拼接的 Map。
     *
     * @param map 原始 schema 片段，键类型不确定
     * @return 同一实例，仅类型被窄化为 Map&lt;String, Object&gt;
     */
    @SuppressWarnings("unchecked")
    private static Map<String, Object> cast(Map<?, ?> map) {
        return (Map<String, Object>) map;
    }

    /**
     * 逐个字段校验类型、枚举、数值边界、字符串长度与数组元素个数，把问题累积进 errors。
     * <p><b>注意：</b>类型不匹配会立即 return，不再做后续枚举与边界判断，所以一次最多报一条类型错误；
     * enum 用 String.valueOf 比较而不是 equals 原值，因为模型常把数字写成字符串，这是刻意放宽，不要改成严格比较；
     * 数值边界用 BigDecimal 比较，避免 double 精度导致的临界值误判（如 0.1+0.2）。
     *
     * @param name   参数名，用于拼装可读错误信息
     * @param schema 该参数的类型 schema 片段
     * @param value  模型给出的实际值，调用方已保证非 null
     * @param errors 错误累积容器，直接原地追加
     */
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

    /**
     * 判断 Java 值是否满足 JSON Schema 的类型名，整数用"值等于其四舍五入"来近似。
     * <p><b>注意：</b>integer 放行 1.0 这类整值浮点，因为 JSON 反序列化后无法区分 1 与 1.0；
     * 未知类型名一律返回 true（fail-open），拼错类型（如把 "string" 写成 "str"）不会报错而是失去校验，
     * 因此工具声明 Schema 时必须使用标准类型名。
     *
     * @param expected Schema 中声明的类型名
     * @param value    待判定的 Java 值，非 null
     * @return 匹配返回 true；类型名无法识别时也返回 true
     */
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
