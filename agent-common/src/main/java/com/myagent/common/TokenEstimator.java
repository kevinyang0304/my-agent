package com.myagent.common;

/**
 * token 估算。用于上下文预算与结果裁剪的近似计算，不与模型厂商的精确分词对齐。
 * 估算策略：CJK 字符按 1.5 字符/token，其余按 4 字符/token，宁可高估。
 */
public final class TokenEstimator {

    /**
     * 私有构造器，禁止实例化。估算逻辑无状态，全部通过静态方法调用。
     */
    private TokenEstimator() {
    }

    /**
     * 估算文本占用的 token 数，用于上下文预算控制与工具结果裁剪。
     * <p><b>注意：</b>这是近似值而非精确分词，宁可高估不可低估；结果与厂商返回的 usage 必然存在偏差，
     * 因此只能用于"裁剪决策"，不能用于计费或配额结算。空文本返回 0，不会返回负数。
     *
     * @param text 待估算的文本，允许为 null 或空串
     * @return 估算出的 token 数，null/空串时为 0
     */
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

    /**
     * 判断单个字符是否属于 CJK 及全角字符区间。
     * <p><b>注意：</b>按 UTF-16 code unit 判断，增补平面的生僻汉字与 emoji 会被归入"其它"分支按 4 字符/token 估算，
     * 会略微低估这类文本的 token 数；本方法只服务于估算，不要当作字符集校验使用。
     *
     * @param c 待判断的单个字符
     * @return 命中 CJK 统一表意文字、扩展 A、CJK 标点或全角区间时返回 true
     */
    private static boolean isCjk(char c) {
        return (c >= 0x4E00 && c <= 0x9FFF)
                || (c >= 0x3400 && c <= 0x4DBF)
                || (c >= 0x3000 && c <= 0x303F)
                || (c >= 0xFF00 && c <= 0xFFEF);
    }
}
