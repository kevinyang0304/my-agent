package com.myagent.common;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * 文本处理工具：截断、脱敏、摘要。工具出参与审计日志都依赖这里，避免敏感信息原样落地。
 */
public final class TextUtils {

    /**
     * 私有构造器，禁止实例化。
     * <p><b>注意：</b>本类为纯静态工具类，所有能力通过静态方法暴露；一旦被实例化说明调用方写错了。
     */
    private TextUtils() {
    }

    /**
     * 判断字符串是否包含有效文本。
     * <p><b>注意：</b>与 {@code value != null && !value.isEmpty()} 不同，纯空白串（如 " "）会被判定为 false，
     * 凡是把用户输入当作"有值"来处理的场景都应使用本方法而非直接判空。
     *
     * @param value 待判断的字符串，允许为 null
     * @return 非 null 且至少包含一个非空白字符时返回 true，否则返回 false
     */
    public static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    /**
     * 按字符数截断，绝不从代理对中间切断。
     * <p><b>注意：</b>maxChars 统计的是 UTF-16 char 数而非真实字符数，emoji 等增补字符占 2 个 char；
     * 截断后会追加"...(已截断)"标记，因此实际返回长度可能超过 maxChars 的直观预期。
     *
     * @param value    待截断的原始文本，允许为 null
     * @param maxChars 保留的最大字符数，小于等于 0 时直接返回空串
     * @return 截断后的文本；入参为 null 时返回 null，未超长时原样返回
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
     * <p><b>注意：</b>本方法按 char 下标切割，不做代理对保护，用于手机号、卡号等 ASCII 为主的场景；
     * 不要用于需要严格保形的内容。返回值长度与入参长度一致（全掩码分支除外）。
     *
     * @param value     待脱敏的原始文本，允许为 null 或空串
     * @param keepStart 保留的起始字符数，需大于等于 0
     * @param keepEnd   保留的末尾字符数，需大于等于 0
     * @return 脱敏后的文本；入参为 null/空串时原样返回，长度不足以保留首尾时返回等长全星号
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
     * <p><b>注意：</b>这是 SHA-256 截断，仅用于审计去标识化与对比，不可用于密码存储（缺少加盐与慢哈希）。
     * 截断到 16 位后存在理论碰撞可能，因此只能用于"同值同摘要"的相等性判断，不能当作唯一标识承诺。
     *
     * @param value 待摘要的原始文本，允许为 null
     * @return 原文本 SHA-256 的前 16 位十六进制摘要；入参为 null 时返回空串
     * @throws IllegalStateException 当前 JVM 不支持 SHA-256 时抛出（正常环境不会发生）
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
