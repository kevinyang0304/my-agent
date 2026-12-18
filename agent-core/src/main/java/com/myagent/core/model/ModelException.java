package com.myagent.core.model;

/**
 * 模型调用异常。携带是否可重试的语义，网关据此决定重试策略。
 */
public class ModelException extends RuntimeException {

    private final boolean retryable;

    public ModelException(String message, boolean retryable, Throwable cause) {
        super(message, cause);
        this.retryable = retryable;
    }

    public boolean retryable() {
        return retryable;
    }
}
