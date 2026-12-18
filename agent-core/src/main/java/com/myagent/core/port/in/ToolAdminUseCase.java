package com.myagent.core.port.in;

import com.myagent.core.tool.spi.ToolDescriptor;

import java.util.List;

/**
 * 工具治理用例。启停操作需要管理员身份，权限校验在服务实现内完成。
 */
public interface ToolAdminUseCase {

    List<ToolDescriptor> listAll();

    void setEnabled(String operatorUserId, String toolName, boolean enabled);
}
