package com.myagent.domain.value;

import com.myagent.common.BizException;

/**
 * 分页参数。统一在构造期做边界收敛，避免各层重复校验。
 */
public record PageQuery(int page, int size) {

    private static final int MAX_SIZE = 100;

    public PageQuery {
        if (page < 1) {
            throw BizException.invalidParam("page 必须大于 0");
        }
        if (size < 1 || size > MAX_SIZE) {
            throw BizException.invalidParam("size 必须在 1 到 " + MAX_SIZE + " 之间");
        }
    }

    public int offset() {
        return (page - 1) * size;
    }

    public static PageQuery of(int page, int size) {
        return new PageQuery(page, size);
    }
}
