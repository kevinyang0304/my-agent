package com.myagent.common;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TokenEstimatorTest {

    @Test
    @DisplayName("空文本估算为 0")
    void shouldReturnZeroForEmpty() {
        assertThat(TokenEstimator.estimate(null)).isZero();
        assertThat(TokenEstimator.estimate("")).isZero();
    }

    @Test
    @DisplayName("中文按字符密度的近似值估算")
    void shouldEstimateCjk() {
        assertThat(TokenEstimator.estimate("你好世界")).isEqualTo(3);
    }

    @Test
    @DisplayName("英文按 4 字符 1 token 估算")
    void shouldEstimateAscii() {
        assertThat(TokenEstimator.estimate("abcdefgh")).isEqualTo(2);
    }
}
