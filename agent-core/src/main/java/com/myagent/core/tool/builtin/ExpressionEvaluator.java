package com.myagent.core.tool.builtin;

/**
 * 安全的四则运算解析器。仅支持数字、+ - * / % ^、括号与空格，不执行任何脚本。
 * 采用递归下降解析，避免引入第三方表达式引擎带来的注入风险。
 */
public final class ExpressionEvaluator {

    private final String expr;
    private int pos;

    /**
     * 绑定待解析表达式，游标从 0 开始逐字符推进。
     * <p><b>注意：</b>解析器持有可变的 pos 游标，一个实例只能用一次、且不线程安全；
     * 因此构造器保持私有，只允许 evaluate 内部即时创建，绝不要把它做成可复用单例。
     *
     * @param expr 待解析的表达式原文，由 evaluate 保证非空且不超长
     */
    private ExpressionEvaluator(String expr) {
        this.expr = expr;
    }

    /**
     * 解析并计算四则表达式，是整个求值入口与唯一的安全边界。
     * <p><b>注意：</b>200 字符上限不只是性能护栏，它还间接限制了递归深度——解析器是递归下降，
     * 无长度上限时一段纯括号的输入会直接 StackOverflowError，而 Error 不是 Exception，工具执行器的 catch 抓不到，
     * 会穿透成整轮对话失败；末尾必须确认游标已到串尾，否则 "1+2abc" 会被算成 3 而静默吞掉剩余字符；
     * 最终结果只保证是有限数值，浮点精度损失（如 0.1+0.2）由调用方用 BigDecimal 自行收敛。
     *
     * @param expression 四则表达式，仅允许数字、+ - * / % ^、括号与空白
     * @return 计算结果，保证非 NaN 且非无穷
     * @throws IllegalArgumentException 表达式为空、超长、含非法字符、括号不匹配、除数为 0 或结果非有限时抛出
     */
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

    /**
     * 解析加减层，把若干项按从左到右的顺序累加或相减。
     * <p><b>注意：</b>加减是左结合，必须用 while 循环而不是递归右子树，否则 "1-2-3" 会被算成 2 而不是 -4；
     * 该层不处理除零与非法字符，遇到无法识别的内容就返回当前值，由上层检查游标是否走到串尾。
     *
     * @return 当前层的计算结果
     * @throws IllegalArgumentException 子项解析失败时由下层向上抛出
     */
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

    /**
     * 解析乘除取模层，优先级高于加减层。
     * <p><b>注意：</b>除数为 0 必须主动拦下并报错，不能依赖 IEEE 754 的 Infinity——一旦放行 Infinity 进入后续运算，
     * 最终结果只会在最外层被判成"非有限数值"，错误信息误导模型；除零判断对 -0.0 同样成立，
     * 而取模的语义是 double 余数，负数取模结果符号跟随被除数，与数学上的模不同。
     *
     * @return 当前层的计算结果
     * @throws IllegalArgumentException 除数为 0 或子项解析失败时抛出
     */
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

    /**
     * 解析一元正负号，让 "-3+5" 与 "--3" 这类写法得到正确结果。
     * <p><b>注意：</b>一元运算通过递归自身实现右结合，"--3" 会嵌套两层，长度限制之外的额外嵌套输入可能加深调用栈；
     * 负号作用在整条幂运算之外，因此 "-2^2" 得到 -4 而不是 4，与常见数学约定一致，改动优先级会悄悄改变结果。
     *
     * @return 带符号的数值
     * @throws IllegalArgumentException 后续层解析失败时向上抛出
     */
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

    /**
     * 解析乘方，指数侧复用一元层以获得右结合语义。
     * <p><b>注意：</b>"2^3^2" 因此被算成 2^9=512 而不是 64；指数过大时 Math.pow 会返回 Infinity，
     * 这里不做拦截，交由最外层的有限性检查统一报错，避免在大数场景下写出重复判断。
     *
     * @return 乘方结果，可能溢出为 Infinity
     * @throws IllegalArgumentException 底数或指数解析失败时向上抛出
     */
    private double parsePower() {
        double base = parsePrimary();
        skipSpaces();
        if (match('^')) {
            return Math.pow(base, parseUnary());
        }
        return base;
    }

    /**
     * 解析括号表达式或数字字面量，是递归的出口。
     * <p><b>注意：</b>只接受数字与小数点，不支持科学计数法与千分位，模型若输出 "1e5" 或 "1,000" 会落到"此处应为数字"；
     * 数字段允许出现多个小数点（如 "1.2.3"），此时由 Double.parseDouble 抛出的 NumberFormatException 被转成参数错误，
     * 这样错误信息更贴近输入而不是暴露底层异常；括号必须在配平后被消耗，否则会报"缺少右括号"。
     *
     * @return 当前括号层级内的计算值或字面量数值
     * @throws IllegalArgumentException 缺少右括号、该位置不是数字或数字格式非法时抛出
     */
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

    /**
     * 仅当游标处字符等于期望字符时前进一位并返回 true，否则不动游标。
     * <p><b>注意：</b>本方法不跳空白，调用前必须先 skipSpaces()，否则 "1 + 2" 会因为空格导致运算符匹配失败；
     * 匹配失败时保持不变是后续各层循环能正确终止的前提，不要改成无条件前进。
     *
     * @param c 期望匹配的字符
     * @return 匹配并已前进返回 true，否则返回 false
     */
    private boolean match(char c) {
        if (pos < expr.length() && expr.charAt(pos) == c) {
            pos++;
            return true;
        }
        return false;
    }

    /**
     * 跳过游标处的所有空白字符，包括换行与制表符。
     * <p><b>注意：</b>空白判定用 Character.isWhitespace，全角空格不属于空白，模型输出全角空格时会报"无法识别的字符"；
     * 本方法不会越界，游标停在串尾是结束解析的合法状态。
     */
    private void skipSpaces() {
        while (pos < expr.length() && Character.isWhitespace(expr.charAt(pos))) {
            pos++;
        }
    }
}
