package com.myagent.core.port.in;

import com.myagent.core.tool.spi.ToolDescriptor;

import java.util.List;

/**
 * 工具治理用例。启停操作需要管理员身份，权限校验在服务实现内完成。
 */
public interface ToolAdminUseCase {

    /**
     * 列出全部工具定义（含已停用的），供管理端展示与启停操作。
     * <p><b>注意：</b>返回内容含 description 与参数 schema，属于内部实现细节，只允许暴露给管理员；
     * 本方法不返回任何密钥或执行结果，也不应被普通对话链路复用，避免工具细节泄露给终端用户。
     *
     * @return 全部工具描述符，若为快照列表则修改它不会影响注册表
     */
    List<ToolDescriptor> listAll();

    /**
     * 启用或停用指定工具，停用后模型侧不再看到该工具定义。
     * <p><b>注意：</b>幂等操作，重复设置同一状态应成功；权限校验必须在实现内基于 operatorUserId 完成，
     * 不能依赖接口层已做过鉴权。停用对进行中的对话不立即生效，模型可能同步继续调用刚被停用的工具，
     * 执行器侧仍需再做一次启用状态兜底判断。
     *
     * @param operatorUserId 操作者用户 ID，用于权限校验与审计留痕
     * @param toolName       工具名，需与注册表精确匹配
     * @param enabled        true 启用、false 停用
     * @throws com.myagent.common.BizException 无管理权限时抛 FORBIDDEN，工具不存在时抛 NOT_FOUND
     */
    void setEnabled(String operatorUserId, String toolName, boolean enabled);
}
