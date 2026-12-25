package com.myagent.core.port.in;

import com.myagent.core.model.AgentEvent;

import java.util.function.Consumer;

/**
 * 对话用例。流式事件通过消费者输出，调用方负责 SSE 封装。
 */
public interface ChatUseCase {

    /**
     * 以流式方式完成一轮对话，事件通过消费者实时输出，SSE 封装由接口层负责。
     * <p><b>注意：</b>本方法阻塞到整轮结束（最长受 60s 总超时约束），必须跑在异步线程上，不能占用 Web 容器请求线程；
     * 客户端断开时消费者会抛 IOException，实现必须捕获并中断 AgentLoop，否则后台会继续空转消耗 token。
     * SSE 响应头一旦发出就无法再改状态码，所有失败只能以 error 事件表达，禁止吞异常后返回空流。
     *
     * @param command       对话命令，含用户、会话与输入内容
     * @param eventConsumer 事件消费者，按 text、tool_start、tool_end、done 或 error 的顺序接收事件
     */
    void stream(ChatCommand command, Consumer<AgentEvent> eventConsumer);
}
