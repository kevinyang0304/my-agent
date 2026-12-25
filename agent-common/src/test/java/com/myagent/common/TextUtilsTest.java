package com.myagent.common;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TextUtilsTest {

    /**
     * 验证超长文本会被截断，并附带"已截断"提示，提醒调用方不要假设返回值与原文等长。
     */
    @Test
    @DisplayName("超长文本被截断并带提示")
    void shouldTruncateLongText() {
        String result = TextUtils.truncate("abcdef", 3);
        assertThat(result).startsWith("abc").contains("已截断");
    }

    /**
     * 验证未超长的文本原样返回，确保截断逻辑不会误伤正常输入。
     */
    @Test
    @DisplayName("短文本保持原样")
    void shouldKeepShortText() {
        assertThat(TextUtils.truncate("abc", 10)).isEqualTo("abc");
    }

    /**
     * 验证脱敏只遮盖中间段，首尾保留位数符合预期（手机号 3+4 场景）。
     */
    @Test
    @DisplayName("脱敏保留首尾")
    void shouldMaskMiddle() {
        assertThat(TextUtils.mask("13800001111", 3, 4)).isEqualTo("138****1111");
    }

    /**
     * 验证摘要长度固定为 16 且同样输入稳定输出，这是审计去标识化对比的前提。
     */
    @Test
    @DisplayName("摘要稳定且定长")
    void shouldDigestDeterministically() {
        String first = TextUtils.digest("hello");
        assertThat(first).hasSize(16).isEqualTo(TextUtils.digest("hello"));
    }
}
