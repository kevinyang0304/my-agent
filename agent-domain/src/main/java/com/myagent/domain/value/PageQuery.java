package com.myagent.domain.value;

import com.myagent.common.BizException;

/**
 * 分页参数。统一在构造期做边界收敛，避免各层重复校验。
 *
 * @param page 页码，从 1 开始，小于 1 时构造失败
 * @param size 每页条数，取值 1 到 100，越界时构造失败
 */
public record PageQuery(int page, int size) {

    private static final int MAX_SIZE = 100;

    /**
     * 构造时立即校验页码与页大小，非法即失败，避免把脏参数放行到 SQL 层。
     * <p><b>注意：</b>page 只有下界没有上界，(page - 1) * size 在 page 极大时会溢出成负数，
     * 这个极端值不会被这里拦住，而是交给 offset() 的计算结果去暴露；
     * 另外校验失败抛的是业务异常而非 IllegalArgumentException，接口层才能映射成 400 而不是 500。
     *
     * @param page 页码，从 1 开始，小于 1 时抛异常
     * @param size 每页条数，取值 1 到 MAX_SIZE（100），越界抛异常
     * @throws BizException page 或 size 越界时抛出参数非法异常
     */
    public PageQuery {
        if (page < 1) {
            throw BizException.invalidParam("page 必须大于 0");
        }
        if (size < 1 || size > MAX_SIZE) {
            throw BizException.invalidParam("size 必须在 1 到 " + MAX_SIZE + " 之间");
        }
    }

    /**
     * 换算出 SQL 的 OFFSET，供仓储直接绑到 LIMIT ? OFFSET ? 上。
     * <p><b>注意：</b>分页方案是 offset 翻页，页数越深数据库要扫描并丢弃的行越多，性能会线性退化；
     * 数据量上去后应改成按 updatedAt 的游标分页，而不是继续加大 MAX_SIZE。
     *
     * @return 需要跳过的记录数，(page - 1) * size，正常情况下非负
     */
    public int offset() {
        return (page - 1) * size;
    }

    /**
     * 静态工厂，让调用处读起来像"取一个分页参数"，语义与 new PageQuery 完全等价。
     * <p><b>注意：</b>工厂方法不做任何纠偏，非法入参照样直接抛异常；
     * 不要指望用 of 就能把前端传来的 page=0 自动改成 1。
     *
     * @param page 页码，从 1 开始
     * @param size 每页条数，1 到 100
     * @return 通过边界校验的分页参数实例
     * @throws BizException page 或 size 越界时抛出
     */
    public static PageQuery of(int page, int size) {
        return new PageQuery(page, size);
    }
}
