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

    /**
     * 注入工具注册表与操作人来源，用于做启停的管理员鉴权。
     * <p><b>注意：</b>管理员判定必须基于库里的用户名再走 SecurityProperties，不能信任调用方传入的角色字段；
     * 本类不加事务注解，改的是内存注册表，回滚语义与数据库事务无关。
     *
     * @param toolRegistry       工具注册表，启停状态的实际持有者
     * @param userRepository     用户仓储，用于把操作人 ID 还原成账号
     * @param securityProperties 安全配置，提供管理员名单
     */
    public ToolAdminService(ToolRegistry toolRegistry,
                            UserRepository userRepository,
                            SecurityProperties securityProperties) {
        this.toolRegistry = toolRegistry;
        this.userRepository = userRepository;
        this.securityProperties = securityProperties;
    }

    /**
     * 列出全部工具及其当前启停状态，供管理后台展示。
     * <p><b>注意：</b>返回的是描述符快照，enabled 字段已与注册表运行时状态合并，不要拿它反向判断注册表里的静态配置；
     * 该列表包含 disabled 工具，直接喂给模型会暴露未启用的能力。
     *
     * @return 全部工具描述符，含已禁用项
     */
    @Override
    public List<ToolDescriptor> listAll() {
        return toolRegistry.descriptors();
    }

    /**
     * 变更指定工具的启停状态，仅管理员可执行。
     * <p><b>注意：</b>禁用立即生效：正在执行中的调用不会被中断，但后续同轮的多步调用会被工具执行器的启用校验拦下；
     * 工具名上线后永不修改，禁用/启用只能用注册时的原名，写错名字会得到 notFound 而不是静默忽略。
     *
     * @param operatorUserId 操作人用户 ID，用于权限校验
     * @param toolName       目标工具名，必须与注册表登记的完全一致
     * @param enabled        true 表示启用，false 表示禁用
     * @throws BizException 操作人不存在或不是管理员、工具名不存在时抛出
     */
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
