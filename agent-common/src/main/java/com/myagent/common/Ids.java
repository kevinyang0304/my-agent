package com.myagent.common;

import java.util.UUID;

/**
 * 主键生成。统一使用 32 位无横线 UUID，避免自增 ID 暴露业务量级。
 */
public final class Ids {

    private Ids() {
    }

    public static String newId() {
        return UUID.randomUUID().toString().replace("-", "");
    }
}
