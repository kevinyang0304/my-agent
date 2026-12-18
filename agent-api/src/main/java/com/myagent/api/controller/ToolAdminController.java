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

    public ToolAdminController(ToolAdminUseCase toolAdminUseCase) {
        this.toolAdminUseCase = toolAdminUseCase;
    }

    @GetMapping
    public ApiResponse<List<ToolDescriptor>> list() {
        return ApiResponse.ok(toolAdminUseCase.listAll());
    }

    @PutMapping("/{toolName}")
    public ApiResponse<Void> toggle(@RequestAttribute(AuthFilter.USER_ID_ATTRIBUTE) String userId,
                                    @PathVariable String toolName,
                                    @Valid @RequestBody ToolToggleRequest request) {
        toolAdminUseCase.setEnabled(userId, toolName, request.enabled());
        return ApiResponse.ok();
    }
}
