package com.myagent.common;

import java.util.UUID;

/**
 * 主键生成。统一使用 32 位无横线 UUID，避免自增 ID 暴露业务量级。
 */
public final class Ids {

    /**
     * 私有构造器，禁止实例化。主键生成是纯函数能力，无需持有状态。
     */
    private Ids() {
    }

    /**
     * 生成一个 32 位无横线 UUID 作为业务主键。
     * <p><b>注意：</b>返回值是随机 UUID（版本 4），不保证单调递增，因此不适合做数据库聚簇索引的排序键，
     * 高频插入场景会造成页分裂；需要有序主键时应改用雪花算法等方案。
     *
     * @return 32 位小写十六进制字符串，每次调用结果不同
     */
    public static String newId() {
        return UUID.randomUUID().toString().replace("-", "");
    }
}
