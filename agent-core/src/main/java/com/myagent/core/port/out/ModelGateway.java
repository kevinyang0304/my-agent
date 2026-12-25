package com.myagent.core.port.out;

import com.myagent.core.model.ModelRequest;
import com.myagent.core.model.ModelResult;

import java.util.function.Consumer;

/**
 * 模型出站端口。实现必须兼容 OpenAI 协议，文本增量实时回调，工具调用在流结束时聚合返回。
 */
public interface ModelGateway {

    /**
     * 发起一次流式模型调用，文本增量实时回调，工具调用在流结束时聚合返回。
     * <p><b>注意：</b>onTextDelta 在 IO 线程上被调用，回调里不能做阻塞操作（写库、同步 HTTP），否则会拖垮整个流；
     * 实现必须兼容 OpenAI 协议，并依据 {@link com.myagent.core.model.ModelException#retryable()} 决定是否重试，
     * 重试次数受 ModelProperties.maxRetries 限制。回调抛出的异常（如客户端断开的 IOException）应向调用方传播，
     * 不要吞掉，否则 AgentLoop 无法感知中断会继续消耗 token。
     *
     * @param request     模型请求，含消息序列、工具定义与采样参数
     * @param onTextDelta 文本增量回调，每收到一个片段调用一次，不能为 null
     * @return 流结束后的聚合结果，含工具调用列表、用量与结束原因
     * @throws com.myagent.core.model.ModelException 调用失败时抛出，retryable 标记该失败是否可重试
     */
    ModelResult stream(ModelRequest request, Consumer<String> onTextDelta);
}
