package com.myagent.common;

/**
 * 统一错误码。code 用于对外的稳定标识，httpStatus 仅由接口层映射，领域层不感知 HTTP。
 */
public enum ErrorCode {

    OK("OK", 200),
    INVALID_PARAM("INVALID_PARAM", 400),
    UNAUTHORIZED("UNAUTHORIZED", 401),
    FORBIDDEN("FORBIDDEN", 403),
    NOT_FOUND("NOT_FOUND", 404),
    CONFLICT("CONFLICT", 409),
    RATE_LIMITED("RATE_LIMITED", 429),
    QUOTA_EXCEEDED("QUOTA_EXCEEDED", 429),
    MODEL_ERROR("MODEL_ERROR", 502),
    INTERNAL_ERROR("INTERNAL_ERROR", 500);

    private final String code;
    private final int httpStatus;

    /**
     * 枚举构造器，绑定对外业务码与 HTTP 状态码。
     * <p><b>注意：</b>code 一旦上线即为对外契约，不允许改名或复用；
     * 同一 HTTP 状态可对应多个业务码（如 RATE_LIMITED 与 QUOTA_EXCEEDED 都是 429），前端必须按 code 而非状态码分支。
     *
     * @param code       对外的稳定业务码字符串
     * @param httpStatus 该错误对应的 HTTP 状态码，仅由接口层使用
     */
    ErrorCode(String code, int httpStatus) {
        this.code = code;
        this.httpStatus = httpStatus;
    }

    /**
     * 获取对外的业务码。
     * <p><b>注意：</b>返回值会被写入响应体并参与前端判断，属于稳定契约，禁止在调用处做大小写转换或拼接。
     *
     * @return 业务码字符串，与枚举名一致
     */
    public String code() {
        return code;
    }

    /**
     * 获取映射的 HTTP 状态码。
     * <p><b>注意：</b>领域层不感知 HTTP，只有接口层的异常处理器可以调用本方法，避免业务代码与传输协议耦合。
     *
     * @return HTTP 状态码，如 400、401、500
     */
    public int httpStatus() {
        return httpStatus;
    }
}
