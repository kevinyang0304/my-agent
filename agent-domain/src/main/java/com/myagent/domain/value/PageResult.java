package com.myagent.domain.value;

import java.util.List;

/**
 * 分页结果。不依赖任何 ORM 分页类型，便于领域层脱离框架。
 */
public record PageResult<T>(List<T> items, long total, int page, int size) {

    /**
     * 把当前页数据、总数与查询参数组装成统一的分页结果。
     * <p><b>注意：</b>items 直接持有调用方传入的 List 引用，不做防御性拷贝；
     * 若上层之后还要改动这个集合，应先自行复制，否则已经返回给调用方的分页结果会被"背地里"修改。
     *
     * @param items 当前页数据，语义上允许空集合，但传 null 不会被拦截
     * @param total 满足条件的总记录数，可为 0
     * @param query 产生本页数据的分页参数，用于回填 page/size，不能为 null
     * @param <T>   元素类型
     * @return 分页结果
     */
    public static <T> PageResult<T> of(List<T> items, long total, PageQuery query) {
        return new PageResult<>(items, total, query.page(), query.size());
    }

    /**
     * 构造空页，用于查询被短路（如无权限、提前返回）时给出与请求一致的分页外壳。
     * <p><b>注意：</b>items 是 List.of() 产生的不可变空集合，调用方若对它做 add 会抛 UnsupportedOperationException；
     * 同时 total 固定为 0，不要拿这个结果去判断"是否真的没有数据"以外的含义。
     *
     * @param query 原始分页参数，保证前端收到的 page/size 与请求一致，不能为 null
     * @param <T>   元素类型
     * @return total 为 0、items 为空列表的分页结果
     */
    public static <T> PageResult<T> empty(PageQuery query) {
        return new PageResult<>(List.of(), 0L, query.page(), query.size());
    }
}
