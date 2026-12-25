package com.myagent.core.tool.builtin;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ExpressionEvaluatorTest {

    /**
     * 验证运算符优先级：乘除先于加减，括号能改变结合顺序。
     */
    @Test
    @DisplayName("遵循先乘除后加减")
    void shouldRespectPrecedence() {
        assertThat(ExpressionEvaluator.evaluate("1+2*3")).isEqualTo(7.0);
        assertThat(ExpressionEvaluator.evaluate("(1+2)*3")).isEqualTo(9.0);
    }

    /**
     * 验证乘方、取模与一元负号在真实表达式中的计算结果。
     */
    @Test
    @DisplayName("支持乘方、取模与负数")
    void shouldSupportPowerModuloAndNegative() {
        assertThat(ExpressionEvaluator.evaluate("2^10")).isEqualTo(1024.0);
        assertThat(ExpressionEvaluator.evaluate("10%3")).isEqualTo(1.0);
        assertThat(ExpressionEvaluator.evaluate("-3+5")).isEqualTo(2.0);
    }

    /**
     * 验证除零被显式拒绝，而不是返回 Infinity 让错误流到最终结果。
     */
    @Test
    @DisplayName("除零必须报错")
    void shouldRejectDivisionByZero() {
        assertThatThrownBy(() -> ExpressionEvaluator.evaluate("1/0"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    /**
     * 验证含非数字字符的表达式被拒绝，确认不会把 "1+abc" 静默算成 1 而丢掉尾部内容。
     */
    @Test
    @DisplayName("非法字符必须报错")
    void shouldRejectIllegalCharacters() {
        assertThatThrownBy(() -> ExpressionEvaluator.evaluate("1+abc"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    /**
     * 验证空白表达式与溢出成无穷的乘方都被拒绝。
     * <p><b>注意：</b>这里只断言异常类型不断言文案，因为错误信息会直接回填给模型、措辞可能随调优变化。
     */
    @Test
    @DisplayName("空表达式与非有限结果必须报错")
    void shouldRejectBlankAndInfinite() {
        assertThatThrownBy(() -> ExpressionEvaluator.evaluate("  "))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ExpressionEvaluator.evaluate("999999^999999"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
