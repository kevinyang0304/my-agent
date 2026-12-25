package com.myagent.common;

/**
 * 统一响应包装。SSE 场景不使用该结构，事件体单独定义。
 */
public record ApiResponse<T>(String code, String message, T data) {

    /**
     * 构造成功响应并携带业务数据。
     * <p><b>注意：</b>code 固定为 {@link ErrorCode#OK}，message 固定为 "success"，
     * 前端据此判断业务成功，不要用自定义 code 表达成功语义。
     *
     * @param data 业务数据，允许为 null（此时 data 字段为 null 而非缺失）
     * @param <T>  业务数据类型
     * @return 包装好的成功响应
     */
    public static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>(ErrorCode.OK.code(), "success", data);
    }

    /**
     * 构造无数据体的成功响应，适用于删除、更新等只关心结果的接口。
     * <p><b>注意：</b>泛型固定为 Void，调用方不要再往 data 里塞内容。
     *
     * @return code 为 OK、data 为 null 的成功响应
     */
    public static ApiResponse<Void> ok() {
        return new ApiResponse<>(ErrorCode.OK.code(), "success", null);
    }

    /**
     * 用字符串错误码构造失败响应。
     * <p><b>注意：</b>code 是前端分支判断的契约，必须是稳定的字符串常量，禁止拼接动态内容（如异常消息、堆栈）。
     * 优先使用 {@link #error(ErrorCode, String)} 以免码值拼写错误。
     *
     * @param code    业务错误码，通常取自 {@link ErrorCode#code()}
     * @param message 面向用户的错误提示，不得包含内部实现细节
     * @param <T>     业务数据类型，失败时无数据
     * @return data 为 null 的失败响应
     */
    public static <T> ApiResponse<T> error(String code, String message) {
        return new ApiResponse<>(code, message, null);
    }

    /**
     * 用枚举错误码构造失败响应。
     * <p><b>注意：</b>HTTP 状态码由接口层根据 {@link ErrorCode#httpStatus()} 另行映射，
     * 本方法只负责响应体，不改变 HTTP 状态；message 需已做过脱敏，避免内部异常信息泄露。
     *
     * @param errorCode 错误码枚举，不能为 null
     * @param message   面向用户的错误提示
     * @param <T>       业务数据类型，失败时无数据
     * @return data 为 null 的失败响应
     */
    public static <T> ApiResponse<T> error(ErrorCode errorCode, String message) {
        return new ApiResponse<>(errorCode.code(), message, null);
    }
}
