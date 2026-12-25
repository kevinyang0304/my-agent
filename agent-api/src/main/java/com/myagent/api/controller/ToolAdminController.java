package com.myagent.api.controller;

import com.myagent.api.dto.ToolToggleRequest;
import com.myagent.api.filter.AuthFilter;
import com.myagent.common.ApiResponse;
import com.myagent.core.port.in.ToolAdminUseCase;
import com.myagent.core.tool.spi.ToolDescriptor;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 工具治理接口。启停操作在服务层校验管理员身份，读接口对已登录用户开放。
 */
@RestController
@RequestMapping("/api/admin/tools")
public class ToolAdminController {

    private final ToolAdminUseCase toolAdminUseCase;

    /**
     * 注入工具治理用例。
     * <p><b>注意：</b>管理员身份校验落在 core 层而不是接口层，避免鉴权规则在多处复制后走样；
     * 因此本类不能省掉 userId 参数，否则服务层无从判断调用者身份。
     *
     * @param toolAdminUseCase 工具治理用例
     */
    public ToolAdminController(ToolAdminUseCase toolAdminUseCase) {
        this.toolAdminUseCase = toolAdminUseCase;
    }

    /**
     * 列出所有已注册工具及其启停状态。
     * <p><b>注意：</b>该接口只要求登录、不要求管理员，描述符会直接进入前端渲染，
     * 因此不能把实现类名、密钥占位、内部端点等字段塞进 ToolDescriptor；
     * 无工具时应返回空列表而不是 null，否则前端遍历会 NPE。
     *
     * @return 工具描述符列表，可能为空但不为 null
     */
    @GetMapping
    public ApiResponse<List<ToolDescriptor>> list() {
        return ApiResponse.ok(toolAdminUseCase.listAll());
    }

    /**
     * 启用或停用指定工具。
     * <p><b>注意：</b>toolName 来自路径，不做预判，工具是否存在与调用者是否为管理员都由 ToolAdminUseCase 校验，
     * 接口层提前判断会造成两套规则；enabled 用包装类型配合 @NotNull，
     * 若换成 boolean 则漏传字段时会被静默当成 false，误把工具停用。
     *
     * @param userId   当前登录用户 ID，用于服务层的管理员校验
     * @param toolName 工具名，路径变量
     * @param request  启停请求体，enabled 不能为 null
     * @return 无数据的成功响应
     */
    @PutMapping("/{toolName}")
    public ApiResponse<Void> toggle(@RequestAttribute(AuthFilter.USER_ID_ATTRIBUTE) String userId,
                                    @PathVariable String toolName,
                                    @Valid @RequestBody ToolToggleRequest request) {
        toolAdminUseCase.setEnabled(userId, toolName, request.enabled());
        return ApiResponse.ok();
    }
}
