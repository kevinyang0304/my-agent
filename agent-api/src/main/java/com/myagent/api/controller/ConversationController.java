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

    /**
     * 注入会话用例。
     * <p><b>注意：</b>归属校验与分页边界收敛都在 core 层，接口层只透传参数，
     * 不要在这里自行拼装 userId 查询条件或补默认值，否则会出现两套不一致的规则。
     *
     * @param conversationUseCase 会话用例
     */
    public ConversationController(ConversationUseCase conversationUseCase) {
        this.conversationUseCase = conversationUseCase;
    }

    /**
     * 为当前登录用户新建会话。
     * <p><b>注意：</b>userId 取自请求属性而非请求体，客户端无法通过传参伪造会话归属；
     * title 允许为 null，默认标题由服务端生成，因此这里不能加 @NotBlank，否则前端省略标题会直接 400。
     *
     * @param request 创建请求体，title 可为空且不超过 200 字符
     * @param userId  当前登录用户 ID，由 AuthFilter 校验令牌后写入
     * @return 新建的会话实体
     */
    @PostMapping
    public ApiResponse<Conversation> create(@Valid @RequestBody ConversationCreateRequest request,
                                            @RequestAttribute(AuthFilter.USER_ID_ATTRIBUTE) String userId) {
        return ApiResponse.ok(conversationUseCase.create(userId, request.title()));
    }

    /**
     * 分页查询当前用户的会话列表。
     * <p><b>注意：</b>page/size 的边界由领域层 PageQuery 统一收敛（从 1 开始、size 上限 100），越界会抛业务异常被映射成 400，
     * 这里不要重复校验；返回的 page/size 以 PageResult 中的实际值为准，不一定等于入参。
     *
     * @param userId 当前登录用户 ID
     * @param page   页码，从 1 开始，缺省 1
     * @param size   每页条数，缺省 20
     * @return 会话分页响应
     */
    @GetMapping
    public ApiResponse<PageResponse<Conversation>> list(
            @RequestAttribute(AuthFilter.USER_ID_ATTRIBUTE) String userId,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        PageResult<Conversation> result = conversationUseCase.list(userId, page, size);
        return ApiResponse.ok(PageResponse.of(result.items(), result.total(), result.page(), result.size()));
    }

    /**
     * 分页读取指定会话的历史消息。
     * <p><b>注意：</b>conversationId 来自路径且不做格式校验，是否存在、是否属于当前用户全部由 ConversationService 判定，
     * 越权访问应抛出业务异常而不是返回空页，否则可以从"空列表"反推会话是否存在；
     * 消息按什么顺序返回由仓储决定，接口层不重排。
     *
     * @param userId         当前登录用户 ID
     * @param conversationId 会话 ID，路径变量
     * @param page           页码，从 1 开始，缺省 1
     * @param size           每页条数，缺省 20
     * @return 消息分页响应
     */
    @GetMapping("/{conversationId}/messages")
    public ApiResponse<PageResponse<Message>> messages(
            @RequestAttribute(AuthFilter.USER_ID_ATTRIBUTE) String userId,
            @PathVariable String conversationId,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        PageResult<Message> result = conversationUseCase.messages(userId, conversationId, page, size);
        return ApiResponse.ok(PageResponse.of(result.items(), result.total(), result.page(), result.size()));
    }

    /**
     * 归档会话，使其从活跃列表移出但保留历史消息。
     * <p><b>注意：</b>归档应为幂等操作，重复调用不应报错，否则前端重试会拿到莫名其妙的失败；
     * 返回体是空数据的成功响应，前端不要靠它判断是否首次归档。
     *
     * @param userId         当前登录用户 ID
     * @param conversationId 待归档会话 ID，路径变量
     * @return 无数据的成功响应
     */
    @PostMapping("/{conversationId}/archive")
    public ApiResponse<Void> archive(@RequestAttribute(AuthFilter.USER_ID_ATTRIBUTE) String userId,
                                     @PathVariable String conversationId) {
        conversationUseCase.archive(userId, conversationId);
        return ApiResponse.ok();
    }
}
