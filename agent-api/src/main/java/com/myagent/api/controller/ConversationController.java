package com.myagent.api.controller;

import com.myagent.api.dto.ConversationCreateRequest;
import com.myagent.api.dto.PageResponse;
import com.myagent.api.filter.AuthFilter;
import com.myagent.common.ApiResponse;
import com.myagent.core.port.in.ConversationUseCase;
import com.myagent.domain.model.Conversation;
import com.myagent.domain.model.Message;
import com.myagent.domain.value.PageResult;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 会话接口。所有操作都以当前登录用户为边界。
 */
@RestController
@RequestMapping("/api/conversations")
public class ConversationController {

    private final ConversationUseCase conversationUseCase;

    public ConversationController(ConversationUseCase conversationUseCase) {
        this.conversationUseCase = conversationUseCase;
    }

    @PostMapping
    public ApiResponse<Conversation> create(@Valid @RequestBody ConversationCreateRequest request,
                                            @RequestAttribute(AuthFilter.USER_ID_ATTRIBUTE) String userId) {
        return ApiResponse.ok(conversationUseCase.create(userId, request.title()));
    }

    @GetMapping
    public ApiResponse<PageResponse<Conversation>> list(
            @RequestAttribute(AuthFilter.USER_ID_ATTRIBUTE) String userId,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        PageResult<Conversation> result = conversationUseCase.list(userId, page, size);
        return ApiResponse.ok(PageResponse.of(result.items(), result.total(), result.page(), result.size()));
    }

    @GetMapping("/{conversationId}/messages")
    public ApiResponse<PageResponse<Message>> messages(
            @RequestAttribute(AuthFilter.USER_ID_ATTRIBUTE) String userId,
            @PathVariable String conversationId,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        PageResult<Message> result = conversationUseCase.messages(userId, conversationId, page, size);
        return ApiResponse.ok(PageResponse.of(result.items(), result.total(), result.page(), result.size()));
    }

    @PostMapping("/{conversationId}/archive")
    public ApiResponse<Void> archive(@RequestAttribute(AuthFilter.USER_ID_ATTRIBUTE) String userId,
                                     @PathVariable String conversationId) {
        conversationUseCase.archive(userId, conversationId);
        return ApiResponse.ok();
    }
}
