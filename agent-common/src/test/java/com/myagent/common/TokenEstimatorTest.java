package com.myagent.common;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TokenEstimatorTest {

    /**
     * 验证 null 与空串都估算为 0，确保上游做上下文预算相减时不会出现负数。
     */
    @Test
    @DisplayName("空文本估算为 0")
    void shouldReturnZeroForEmpty() {
        assertThat(TokenEstimator.estimate(null)).isZero();
        assertThat(TokenEstimator.estimate("")).isZero();
    }

    /**
     * 验证中文按 1.5 字符/token 向上取整估算（4 个汉字约 3 个 token）。
     */
    @Test
    @DisplayName("中文按字符密度的近似值估算")
    void shouldEstimateCjk() {
        assertThat(TokenEstimator.estimate("你好世界")).isEqualTo(3);
    }

    /**
     * 验证 ASCII 按 4 字符/token 估算（8 个字母约 2 个 token）。
     */
    @Test
    @DisplayName("英文按 4 字符 1 token 估算")
    void shouldEstimateAscii() {
        assertThat(TokenEstimator.estimate("abcdefgh")).isEqualTo(2);
    }
}
