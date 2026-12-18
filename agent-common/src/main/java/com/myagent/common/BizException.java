package com.myagent.common;

/**
 * 业务异常。所有可预期失败都用它表达，接口层统一转换为标准响应，避免异常信息直出。
 */
public class BizException extends RuntimeException {

    private final ErrorCode errorCode;

    public BizException(ErrorCode errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    public BizException(ErrorCode errorCode, String message, Throwable cause) {
        super(message, cause);
        this.errorCode = errorCode;
    }

    public ErrorCode errorCode() {
        return errorCode;
    }

    public static BizException invalidParam(String message) {
        return new BizException(ErrorCode.INVALID_PARAM, message);
    }

    public static BizException unauthorized(String message) {
        return new BizException(ErrorCode.UNAUTHORIZED, message);
    }

    public static BizException forbidden(String message) {
        return new BizException(ErrorCode.FORBIDDEN, message);
    }

    public static BizException notFound(String message) {
        return new BizException(ErrorCode.NOT_FOUND, message);
    }

    public static BizException rateLimited(String message) {
        return new BizException(ErrorCode.RATE_LIMITED, message);
    }

    public static BizException modelError(String message, Throwable cause) {
        return new BizException(ErrorCode.MODEL_ERROR, message, cause);
    }

    public static BizException internal(String message, Throwable cause) {
        return new BizException(ErrorCode.INTERNAL_ERROR, message, cause);
    }
}
