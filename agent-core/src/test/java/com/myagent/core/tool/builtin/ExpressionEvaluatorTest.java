package com.myagent.core.tool.builtin;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ExpressionEvaluatorTest {

    @Test
    @DisplayName("遵循先乘除后加减")
    void shouldRespectPrecedence() {
        assertThat(ExpressionEvaluator.evaluate("1+2*3")).isEqualTo(7.0);
        assertThat(ExpressionEvaluator.evaluate("(1+2)*3")).isEqualTo(9.0);
    }

    @Test
    @DisplayName("支持乘方、取模与负数")
    void shouldSupportPowerModuloAndNegative() {
        assertThat(ExpressionEvaluator.evaluate("2^10")).isEqualTo(1024.0);
        assertThat(ExpressionEvaluator.evaluate("10%3")).isEqualTo(1.0);
        assertThat(ExpressionEvaluator.evaluate("-3+5")).isEqualTo(2.0);
    }

    @Test
    @DisplayName("除零必须报错")
    void shouldRejectDivisionByZero() {
        assertThatThrownBy(() -> ExpressionEvaluator.evaluate("1/0"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("非法字符必须报错")
    void shouldRejectIllegalCharacters() {
        assertThatThrownBy(() -> ExpressionEvaluator.evaluate("1+abc"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("空表达式与非有限结果必须报错")
    void shouldRejectBlankAndInfinite() {
        assertThatThrownBy(() -> ExpressionEvaluator.evaluate("  "))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ExpressionEvaluator.evaluate("999999^999999"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
