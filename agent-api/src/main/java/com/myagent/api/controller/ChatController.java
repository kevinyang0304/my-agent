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

    public ChatController(ChatUseCase chatUseCase,
                          @Qualifier("chatExecutor") ExecutorService chatExecutor) {
        this.chatUseCase = chatUseCase;
        this.chatExecutor = chatExecutor;
    }

    @PostMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(@Valid @RequestBody ChatRequest request,
                             @RequestAttribute(AuthFilter.USER_ID_ATTRIBUTE) String userId) {
        SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MS);
        emitter.onTimeout(emitter::complete);
        emitter.onError(error -> log.debug("SSE 连接异常 userId={}", userId));
        chatExecutor.submit(() -> handle(emitter, request, userId));
        return emitter;
    }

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

    private void send(SseEmitter emitter, AgentEvent event) {
        try {
            emitter.send(SseEmitter.event()
                    .name(event.type())
                    .data(event.payload(), MediaType.APPLICATION_JSON));
        } catch (Exception e) {
            throw new SseClosedException();
        }
    }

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
