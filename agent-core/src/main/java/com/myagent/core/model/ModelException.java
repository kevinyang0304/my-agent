package com.myagent.core.model;

/**
 * 模型调用异常。携带是否可重试的语义，网关据此决定重试策略。
 */
public class ModelException extends RuntimeException {

    private final boolean retryable;

    /**
     * 构造携带重试语义的模型调用异常，让网关在不感知具体供应商的前提下决定是否重试。
     * <p><b>注意：</b>retryable 直接决定网关是否重放请求，只有连接失败、429、5xx 这类可安全重放的失败才置 true；
     * 参数非法、鉴权失败、上下超长置 true 只会放大故障面并重复消耗 token。cause 必须传入，
     * 否则会丢失上游响应体与堆栈，线上只看到一句 message 无法定位。
     *
     * @param message   失败描述，会进入日志与上层 BizException 的提示，不得包含 apiKey 等敏感信息
     * @param retryable 是否允许网关自动重试本次失败
     * @param cause     上游原始异常，用于保留堆栈，通常不为 null
     */
    public ModelException(String message, boolean retryable, Throwable cause) {
        super(message, cause);
        this.retryable = retryable;
    }

    /**
     * 查询本次失败是否允许重试。
     * <p><b>注意：</b>该值只是「可以重试」的建议，最终能否重试仍受 ModelProperties.maxRetries 与对话总超时约束；
     * 不要用它推断错误类型，需要区分错误请结合 message 或上游状态码。
     *
     * @return 构造时传入的可重试标记
     */
    public boolean retryable() {
        return retryable;
    }
}
