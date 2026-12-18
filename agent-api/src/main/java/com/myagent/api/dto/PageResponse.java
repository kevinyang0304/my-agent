package com.myagent.api.dto;

import java.util.List;

/**
 * 分页响应包装。与领域层 PageResult 解耦，避免前端依赖内部结构。
 */
public record PageResponse<T>(List<T> items, long total, int page, int size) {

    public static <T> PageResponse<T> of(List<T> items, long total, int page, int size) {
        return new PageResponse<>(items, total, page, size);
    }
}
