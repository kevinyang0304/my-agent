package com.myagent.common;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * 文本处理工具：截断、脱敏、摘要。工具出参与审计日志都依赖这里，避免敏感信息原样落地。
 */
public final class TextUtils {

    private TextUtils() {
    }

    public static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    /**
     * 按字符数截断，绝不从代理对中间切断。
     */
    public static String truncate(String value, int maxChars) {
        if (value == null) {
            return null;
        }
        if (maxChars <= 0) {
            return "";
        }
        if (value.length() <= maxChars) {
            return value;
        }
        int end = maxChars;
        if (Character.isHighSurrogate(value.charAt(end - 1))) {
            end--;
        }
        return value.substring(0, end) + "...(已截断)";
    }

    /**
     * 保留首尾的脱敏，长度不足时整体掩码。
     */
    public static String mask(String value, int keepStart, int keepEnd) {
        if (value == null || value.isEmpty()) {
            return value;
        }
        int len = value.length();
        if (len <= keepStart + keepEnd) {
            return "*".repeat(len);
        }
        return value.substring(0, keepStart)
                + "*".repeat(len - keepStart - keepEnd)
                + value.substring(len - keepEnd);
    }

    /**
     * 用于审计的不可逆摘要，只保留前 16 位十六进制。
     */
    public static String digest(String value) {
        if (value == null) {
            return "";
        }
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash).substring(0, 16);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }
}
