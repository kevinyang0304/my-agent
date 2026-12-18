package com.myagent.core.tool.builtin;

/**
 * 安全的四则运算解析器。仅支持数字、+ - * / % ^、括号与空格，不执行任何脚本。
 * 采用递归下降解析，避免引入第三方表达式引擎带来的注入风险。
 */
public final class ExpressionEvaluator {

    private final String expr;
    private int pos;

    private ExpressionEvaluator(String expr) {
        this.expr = expr;
    }

    public static double evaluate(String expression) {
        if (expression == null || expression.isBlank()) {
            throw new IllegalArgumentException("表达式不能为空");
        }
        if (expression.length() > 200) {
            throw new IllegalArgumentException("表达式过长，最多 200 个字符");
        }
        ExpressionEvaluator parser = new ExpressionEvaluator(expression);
        double value = parser.parseExpression();
        parser.skipSpaces();
        if (parser.pos < parser.expr.length()) {
            throw new IllegalArgumentException("存在无法识别的字符: " + parser.expr.charAt(parser.pos));
        }
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            throw new IllegalArgumentException("计算结果不是有限数值");
        }
        return value;
    }

    private double parseExpression() {
        double value = parseTerm();
        while (true) {
            skipSpaces();
            if (match('+')) {
                value += parseTerm();
            } else if (match('-')) {
                value -= parseTerm();
            } else {
                return value;
            }
        }
    }

    private double parseTerm() {
        double value = parseUnary();
        while (true) {
            skipSpaces();
            if (match('*')) {
                value *= parseUnary();
            } else if (match('/')) {
                double divisor = parseUnary();
                if (divisor == 0) {
                    throw new IllegalArgumentException("除数不能为 0");
                }
                value /= divisor;
            } else if (match('%')) {
                double divisor = parseUnary();
                if (divisor == 0) {
                    throw new IllegalArgumentException("取模的除数不能为 0");
                }
                value %= divisor;
            } else {
                return value;
            }
        }
    }

    private double parseUnary() {
        skipSpaces();
        if (match('-')) {
            return -parseUnary();
        }
        if (match('+')) {
            return parseUnary();
        }
        return parsePower();
    }

    private double parsePower() {
        double base = parsePrimary();
        skipSpaces();
        if (match('^')) {
            return Math.pow(base, parseUnary());
        }
        return base;
    }

    private double parsePrimary() {
        skipSpaces();
        if (match('(')) {
            double value = parseExpression();
            skipSpaces();
            if (!match(')')) {
                throw new IllegalArgumentException("缺少右括号");
            }
            return value;
        }
        int start = pos;
        while (pos < expr.length() && (Character.isDigit(expr.charAt(pos)) || expr.charAt(pos) == '.')) {
            pos++;
        }
        if (start == pos) {
            String found = pos < expr.length() ? String.valueOf(expr.charAt(pos)) : "表达式结尾";
            throw new IllegalArgumentException("此处应为数字，实际为: " + found);
        }
        try {
            return Double.parseDouble(expr.substring(start, pos));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("数字格式错误: " + expr.substring(start, pos));
        }
    }

    private boolean match(char c) {
        if (pos < expr.length() && expr.charAt(pos) == c) {
            pos++;
            return true;
        }
        return false;
    }

    private void skipSpaces() {
        while (pos < expr.length() && Character.isWhitespace(expr.charAt(pos))) {
            pos++;
        }
    }
}
