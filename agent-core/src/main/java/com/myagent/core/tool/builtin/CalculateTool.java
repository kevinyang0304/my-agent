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

    @Override
    public ToolDescriptor descriptor() {
        return DESCRIPTOR;
    }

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
