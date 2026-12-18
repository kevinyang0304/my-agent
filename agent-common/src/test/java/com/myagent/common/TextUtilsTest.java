package com.myagent.common;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TextUtilsTest {

    @Test
    @DisplayName("超长文本被截断并带提示")
    void shouldTruncateLongText() {
        String result = TextUtils.truncate("abcdef", 3);
        assertThat(result).startsWith("abc").contains("已截断");
    }

    @Test
    @DisplayName("短文本保持原样")
    void shouldKeepShortText() {
        assertThat(TextUtils.truncate("abc", 10)).isEqualTo("abc");
    }

    @Test
    @DisplayName("脱敏保留首尾")
    void shouldMaskMiddle() {
        assertThat(TextUtils.mask("13800001111", 3, 4)).isEqualTo("138****1111");
    }

    @Test
    @DisplayName("摘要稳定且定长")
    void shouldDigestDeterministically() {
        String first = TextUtils.digest("hello");
        assertThat(first).hasSize(16).isEqualTo(TextUtils.digest("hello"));
    }
}
