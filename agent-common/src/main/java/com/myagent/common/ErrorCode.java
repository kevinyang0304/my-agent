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

    ErrorCode(String code, int httpStatus) {
        this.code = code;
        this.httpStatus = httpStatus;
    }

    public String code() {
        return code;
    }

    public int httpStatus() {
        return httpStatus;
    }
}
