package com.myagent.api.dto;

import java.util.List;

/**
 * 分页响应包装。与领域层 PageResult 解耦，避免前端依赖内部结构。
 */
public record PageResponse<T>(List<T> items, long total, int page, int size) {

    /**
     * 用领域分页结果组装响应包装，把 PageResult 结构转换成前端契约。
     * <p><b>注意：</b>items 原样透传，既不做 null 兜底也不做拷贝，调用方传入的 List 之后被修改会直接反映到已返回的响应上；
     * total 是符合条件的总记录数而非当前页条数，前端分页器要按 total 算页数；
     * page/size 应传领域结果中的实际值，不要传请求入参，否则越界被收敛后前端算出的总数会对不上。
     *
     * @param items 当前页数据，允许为 null
     * @param total 符合条件的总记录数
     * @param page  当前页码，从 1 开始
     * @param size  每页条数
     * @param <T>   元素类型
     * @return 分页响应包装
     */
    public static <T> PageResponse<T> of(List<T> items, long total, int page, int size) {
        return new PageResponse<>(items, total, page, size);
    }
}
