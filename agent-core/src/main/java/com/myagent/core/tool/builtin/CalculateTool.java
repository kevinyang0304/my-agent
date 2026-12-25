package com.myagent.core.tool.builtin;

import com.myagent.core.tool.spi.AgentTool;
import com.myagent.core.tool.spi.Tool;
import com.myagent.core.tool.spi.ToolContext;
import com.myagent.core.tool.spi.ToolDescriptor;
import com.myagent.core.tool.spi.ToolErrorCode;
import com.myagent.core.tool.spi.ToolResult;
import com.myagent.core.tool.spi.ToolRiskLevel;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Map;

/**
 * 计算工具。模型做算术不可靠，凡是需要精确结果的计算都必须走该工具。
 */
@AgentTool
public class CalculateTool implements Tool {

    private static final ToolDescriptor DESCRIPTOR = new ToolDescriptor(
            "calculate_expression",
            "执行精确的数学计算。当用户需要进行加减乘除、乘方、取模或带括号的四则运算时调用，否则不要调用。仅支持数字、+ - * / % ^ 与括号，不支持变量、函数或任何文字。返回计算结果数值。",
            Map.of(
                    "type", "object",
                    "properties", Map.of(
                            "expression", Map.of("type", "string", "minLength", 1, "maxLength", 200,
                                    "description", "数学表达式，例如 (12.5+7)*3 或 2^10")),
                    "required", List.of("expression"),
                    "additionalProperties", false),
            ToolRiskLevel.L0,
            1000L,
            true,
            true,
            1);

    /**
     * 返回固定描述符，声明这是一个零副作用的只读工具。
     * <p><b>注意：</b>description 里明确写了"不支持变量、函数或任何文字"，这是给模型的负向约束，
     * 漏掉它模型就会尝试传 sqrt(2) 之类的内容；name 上线后永不修改，改成别的名字等于让模型侧的工具调用行为突变。
     *
     * @return 工具描述符常量，风险等级 L0、幂等、超时 1000ms
     */
    @Override
    public ToolDescriptor descriptor() {
        return DESCRIPTOR;
    }

    /**
     * 用内置的安全解析器求值，并把结果规范成最多 10 位小数的十进制字符串。
     * <p><b>注意：</b>BigDecimal.valueOf 走 Double.toString，只能挽回浮点误差的显示形态（0.30000000000000004 → 0.3），
     * 并不能恢复已丢失的精度，涉及金额必须由业务侧另用 BigDecimal 逐步运算；
     * 解析失败统一转成 PARAM_INVALID 回填给模型，让它改写表达式重试，绝不能让它抛出去变成 UPSTREAM_ERROR。
     *
     * @param context   执行上下文，本工具不读取其中任何字段
     * @param arguments 已校验的参数，expression 缺失时按空串处理并触发解析错误
     * @return 成功时携带表达式与结果的字符串形式，失败时返回参数非法错误
     */
    @Override
    public ToolResult execute(ToolContext context, Map<String, Object> arguments) {
        String expression = arguments.get("expression") instanceof String value ? value : "";
        double raw;
        try {
            raw = ExpressionEvaluator.evaluate(expression);
        } catch (IllegalArgumentException e) {
            return ToolResult.fail(ToolErrorCode.PARAM_INVALID, e.getMessage());
        }
        BigDecimal result = BigDecimal.valueOf(raw).setScale(10, RoundingMode.HALF_UP).stripTrailingZeros();
        return ToolResult.ok(Map.of("expression", expression, "result", result.toPlainString()),
                "表达式 " + expression + " 的计算结果是 " + result.toPlainString());
    }
}
