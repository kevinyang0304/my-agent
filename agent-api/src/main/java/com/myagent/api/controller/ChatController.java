package com.myagent.api.controller;

import com.myagent.api.dto.ChatRequest;
import com.myagent.api.filter.AuthFilter;
import com.myagent.common.BizException;
import com.myagent.common.ErrorCode;
import com.myagent.core.model.AgentEvent;
import com.myagent.core.port.in.ChatCommand;
import com.myagent.core.port.in.ChatUseCase;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.concurrent.ExecutorService;

/**
 * 对话接口。使用 POST + SSE，前端通过 fetch 流式读取，避免 EventSource 无法携带鉴权头的问题。
 * 事件类型：text / tool_start / tool_end / done / error。
 */
@RestController
@RequestMapping("/api/chat")
public class ChatController {

    private static final Logger log = LoggerFactory.getLogger(ChatController.class);
    private static final long SSE_TIMEOUT_MS = 180_000L;

    private final ChatUseCase chatUseCase;
    private final ExecutorService chatExecutor;

    /**
     * 注入对话用例与专用虚拟线程池。
     * <p><b>注意：</b>chatExecutor 必须带 @Qualifier 精确限定，容器里若出现其它 ExecutorService 类型的 bean
     * 会直接注入歧义并启动失败；不要把线程池换成 Spring 默认的 TaskExecutor，
     * 默认池线程数有限，长连接会把后续请求全部堵死。
     *
     * @param chatUseCase  对话用例，驱动 Agent 循环并通过回调吐出事件
     * @param chatExecutor 承载 SSE 推送的虚拟线程池，不能复用 Tomcat 请求线程
     */
    public ChatController(ChatUseCase chatUseCase,
                          @Qualifier("chatExecutor") ExecutorService chatExecutor) {
        this.chatUseCase = chatUseCase;
        this.chatExecutor = chatExecutor;
    }

    /**
     * 建立 SSE 长连接，把 Agent 事件流式推给前端。
     * <p><b>注意：</b>用 POST 而非 GET 是因为原生 EventSource 无法附加 Authorization 头，
     * 前端只能 fetch + ReadableStream 自行解析事件流；方法必须立刻返回 SseEmitter，
     * 业务提交到 chatExecutor 执行，任何在这里同步调用模型的做法都会占死 Tomcat 请求线程；
     * SseEmitter 必须带超时并注册 onTimeout/onError，否则客户端异常掉线后连接一直挂着占内存；
     * 超时回调里只 complete，不再尝试写事件——此时连接已废，写入只会抛异常。
     *
     * @param request 对话请求体，content 必填，conversationId 为空表示新建会话
     * @param userId  由 AuthFilter 校验令牌后写入请求属性的用户 ID，用于限定会话归属
     * @return 已注册超时与错误回调、业务异步执行的 SseEmitter
     */
    @PostMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(@Valid @RequestBody ChatRequest request,
                             @RequestAttribute(AuthFilter.USER_ID_ATTRIBUTE) String userId) {
        SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MS);
        emitter.onTimeout(emitter::complete);
        emitter.onError(error -> log.debug("SSE 连接异常 userId={}", userId));
        chatExecutor.submit(() -> handle(emitter, request, userId));
        return emitter;
    }

    /**
     * 在虚拟线程中跑完一次对话，把事件逐条写给客户端后关闭连接。
     * <p><b>注意：</b>send 失败会转成 SseClosedException 中断 Agent 循环，这是刻意设计：
     * 客户端已断开时继续调用模型只会白烧 token，绝不能在 send 失败后吞异常继续循环；
     * 三条 catch 分支都必须显式 complete，否则连接要等到 180s 超时才释放；
     * 错误事件用 safeSend 而非 send，避免推送失败再次抛异常掩盖原始错误。
     *
     * @param emitter 与本次 HTTP 请求绑定的 SSE 输出端，不可跨请求复用
     * @param request 对话请求体
     * @param userId  当前登录用户 ID，用于会话归属校验与日志定位
     */
    private void handle(SseEmitter emitter, ChatRequest request, String userId) {
        try {
            chatUseCase.stream(
                    new ChatCommand(userId, request.conversationId(), request.content()),
                    event -> send(emitter, event));
            emitter.complete();
        } catch (SseClosedException e) {
            log.debug("客户端已断开，终止推送 userId={}", userId);
            emitter.complete();
        } catch (BizException e) {
            safeSend(emitter, AgentEvent.error(e.errorCode().code(), e.getMessage()));
            emitter.complete();
        } catch (Exception e) {
            log.error("对话处理失败 userId={}", userId, e);
            safeSend(emitter, AgentEvent.error(ErrorCode.INTERNAL_ERROR.code(), "服务异常，请稍后重试"));
            emitter.complete();
        }
    }

    /**
     * 把单个 Agent 事件写成 SSE 帧，事件名即事件类型，载荷按 JSON 序列化。
     * <p><b>注意：</b>SseEmitter.send 不是线程安全的，同一连接内的推送必须串行执行，
     * 不要把回调丢给多个线程并发写，否则帧会互相穿插导致前端解析错乱；
     * 任何发送异常（含客户端断开引发的 IOException）都统一转成 SseClosedException，
     * 由 handle 当作"客户端已断开"处理并终止循环。
     *
     * @param emitter 目标 SSE 连接
     * @param event   待推送事件，type 作为事件名，payload 由 Jackson 序列化为 JSON
     * @throws SseClosedException 连接已关闭或写入失败时抛出，用于中断 Agent 循环
     */
    private void send(SseEmitter emitter, AgentEvent event) {
        try {
            emitter.send(SseEmitter.event()
                    .name(event.type())
                    .data(event.payload(), MediaType.APPLICATION_JSON));
        } catch (Exception e) {
            throw new SseClosedException();
        }
    }

    /**
     * 尽力推送事件，失败只记 debug 日志而不打断流程。
     * <p><b>注意：</b>只用于 error 这类收尾事件：此时连接可能已断，再抛异常会盖掉真正导致失败的原始异常；
     * 业务事件必须走 send，否则客户端断开会拿不到中断信号，Agent 会带着已废弃的连接继续耗 token。
     *
     * @param emitter 目标 SSE 连接
     * @param event   待推送事件，通常为错误事件
     */
    private void safeSend(SseEmitter emitter, AgentEvent event) {
        try {
            emitter.send(SseEmitter.event()
                    .name(event.type())
                    .data(event.payload(), MediaType.APPLICATION_JSON));
        } catch (Exception ignored) {
            log.debug("错误事件推送失败，连接可能已关闭");
        }
    }

    /**
     * 客户端断开的内部信号，用于中断 Agent 循环，避免继续消耗模型 token。
     */
    private static final class SseClosedException extends RuntimeException {
    }
}
