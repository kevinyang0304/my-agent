package com.myagent.common;

/**
 * token 估算。用于上下文预算与结果裁剪的近似计算，不与模型厂商的精确分词对齐。
 * 估算策略：CJK 字符按 1.5 字符/token，其余按 4 字符/token，宁可高估。
 */
public final class TokenEstimator {

    private TokenEstimator() {
    }

    public static int estimate(String text) {
        if (text == null || text.isEmpty()) {
            return 0;
        }
        int cjk = 0;
        int other = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (isCjk(c)) {
                cjk++;
            } else {
                other++;
            }
        }
        return (int) Math.ceil(cjk / 1.5d) + (int) Math.ceil(other / 4.0d);
    }

    private static boolean isCjk(char c) {
        return (c >= 0x4E00 && c <= 0x9FFF)
                || (c >= 0x3400 && c <= 0x4DBF)
                || (c >= 0x3000 && c <= 0x303F)
                || (c >= 0xFF00 && c <= 0xFFEF);
    }
}
