package com.myagent.core.service;

import com.myagent.common.BizException;
import com.myagent.core.config.SecurityProperties;
import com.myagent.core.port.in.ToolAdminUseCase;
import com.myagent.core.tool.registry.ToolRegistry;
import com.myagent.core.tool.spi.ToolDescriptor;
import com.myagent.domain.model.UserAccount;
import com.myagent.domain.repository.UserRepository;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 工具治理实现。启停属于高危操作，仅管理员可执行。
 */
@Service
public class ToolAdminService implements ToolAdminUseCase {

    private final ToolRegistry toolRegistry;
    private final UserRepository userRepository;
    private final SecurityProperties securityProperties;

    public ToolAdminService(ToolRegistry toolRegistry,
                            UserRepository userRepository,
                            SecurityProperties securityProperties) {
        this.toolRegistry = toolRegistry;
        this.userRepository = userRepository;
        this.securityProperties = securityProperties;
    }

    @Override
    public List<ToolDescriptor> listAll() {
        return toolRegistry.descriptors();
    }

    @Override
    public void setEnabled(String operatorUserId, String toolName, boolean enabled) {
        UserAccount operator = userRepository.findById(operatorUserId)
                .orElseThrow(() -> BizException.forbidden("无权限操作工具"));
        if (!securityProperties.isAdmin(operator.username())) {
            throw BizException.forbidden("仅管理员可以变更工具状态");
        }
        toolRegistry.setEnabled(toolName, enabled);
    }
}
