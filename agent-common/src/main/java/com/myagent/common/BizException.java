package com.myagent.common;

/**
 * 业务异常。所有可预期失败都用它表达，接口层统一转换为标准响应，避免异常信息直出。
 */
public class BizException extends RuntimeException {

    private final ErrorCode errorCode;

    /**
     * 构造不带根因的业务异常。
     * <p><b>注意：</b>只用于可预期的业务失败（参数非法、无权限、资源不存在等）；
     * 真正的系统故障必须走带 cause 的构造器，否则会丢失堆栈，线上无法定位。
     *
     * @param errorCode 错误码枚举，决定接口层返回的业务码与 HTTP 状态，不能为 null
     * @param message   面向用户的错误提示，禁止拼接内部异常信息或 SQL
     */
    public BizException(ErrorCode errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    /**
     * 构造带根因的业务异常，用于包装底层失败（如模型调用、数据库异常）。
     * <p><b>注意：</b>cause 仅用于日志与排查，不会透出给客户端；
     * 包装时不要在 message 中重复打印 cause 的内容，避免同一堆栈在日志里出现两遍。
     *
     * @param errorCode 错误码枚举，不能为 null
     * @param message   面向用户的错误提示
     * @param cause     导致本次失败的原始异常，用于保留堆栈
     */
    public BizException(ErrorCode errorCode, String message, Throwable cause) {
        super(message, cause);
        this.errorCode = errorCode;
    }

    /**
     * 获取本次异常携带的业务错误码。
     * <p><b>注意：</b>全局异常处理器依赖该值做 HTTP 状态映射，不要在捕获后重新包装成其它码，
     * 否则会把"限流 429"之类的语义错误地降级成 500。
     *
     * @return 构造时传入的错误码枚举，非 null
     */
    public ErrorCode errorCode() {
        return errorCode;
    }

    /**
     * 构造参数非法异常，对应业务码 INVALID_PARAM。
     * <p><b>注意：</b>message 会直接展示给用户，应说明"哪里错了"，且不得回显敏感入参原文。
     *
     * @param message 具体的参数校验失败原因
     * @return 错误码为 INVALID_PARAM 的业务异常实例
     */
    public static BizException invalidParam(String message) {
        return new BizException(ErrorCode.INVALID_PARAM, message);
    }

    /**
     * 构造未认证异常，对应业务码 UNAUTHORIZED（HTTP 401）。
     * <p><b>注意：</b>message 不要区分"用户不存在"与"密码错误"，避免账号枚举攻击。
     *
     * @param message 未认证原因描述
     * @return 错误码为 UNAUTHORIZED 的业务异常实例
     */
    public static BizException unauthorized(String message) {
        return new BizException(ErrorCode.UNAUTHORIZED, message);
    }

    /**
     * 构造无权限异常，对应业务码 FORBIDDEN（HTTP 403）。
     * <p><b>注意：</b>鉴权通过但越权访问他人资源时使用；不要用它表达"未登录"，那是 UNAUTHORIZED 的语义。
     *
     * @param message 越权原因描述
     * @return 错误码为 FORBIDDEN 的业务异常实例
     */
    public static BizException forbidden(String message) {
        return new BizException(ErrorCode.FORBIDDEN, message);
    }

    /**
     * 构造资源不存在异常，对应业务码 NOT_FOUND（HTTP 404）。
     * <p><b>注意：</b>越权场景下建议直接返回 404 而非 403，避免通过状态码探测他人资源是否存在。
     *
     * @param message 资源缺失描述
     * @return 错误码为 NOT_FOUND 的业务异常实例
     */
    public static BizException notFound(String message) {
        return new BizException(ErrorCode.NOT_FOUND, message);
    }

    /**
     * 构造限流异常，对应业务码 RATE_LIMITED（HTTP 429）。
     * <p><b>注意：</b>message 应提示用户稍后重试；本异常不带 cause，属于预期内的流量控制，不要记 error 级日志。
     *
     * @param message 限流提示文案
     * @return 错误码为 RATE_LIMITED 的业务异常实例
     */
    public static BizException rateLimited(String message) {
        return new BizException(ErrorCode.RATE_LIMITED, message);
    }

    /**
     * 构造模型调用失败异常，对应业务码 MODEL_ERROR（HTTP 502）。
     * <p><b>注意：</b>必须传入 cause 以保留上游堆栈；但要把上游返回的原始报文（可能含密钥、内网地址）
     * 过滤后再写进 message，上层只做整体兜底转换。
     *
     * @param message 面向用户的模型失败提示
     * @param cause   上游模型调用抛出的原始异常
     * @return 错误码为 MODEL_ERROR 的业务异常实例
     */
    public static BizException modelError(String message, Throwable cause) {
        return new BizException(ErrorCode.MODEL_ERROR, message, cause);
    }

    /**
     * 构造内部错误异常，对应业务码 INTERNAL_ERROR（HTTP 500）。
     * <p><b>注意：</b>对外 message 统一用模糊文案，真实原因只通过 cause 进日志；
     * 这类异常应当触发告警，出现即代表代码或依赖有缺陷。
     *
     * @param message 对外暴露的兜底提示
     * @param cause   真实的内部异常
     * @return 错误码为 INTERNAL_ERROR 的业务异常实例
     */
    public static BizException internal(String message, Throwable cause) {
        return new BizException(ErrorCode.INTERNAL_ERROR, message, cause);
    }
}
