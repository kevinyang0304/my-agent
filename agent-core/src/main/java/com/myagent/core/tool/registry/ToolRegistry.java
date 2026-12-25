package com.myagent.core.tool.registry;

import com.myagent.core.tool.spi.Tool;
import com.myagent.core.tool.spi.ToolDescriptor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 工具注册表。启动期完成注册与合法性校验，任何非法工具都会导致启动失败。
 * 运行时维护启停开关，与描述符中的静态 enabled 解耦。
 */
@Component
public class ToolRegistry {

    private static final Logger log = LoggerFactory.getLogger(ToolRegistry.class);

    private final Map<String, Tool> tools = new ConcurrentHashMap<>();
    private final Set<String> disabled = ConcurrentHashMap.newKeySet();

    /**
     * 启动期一次性收集所有 Tool Bean 并按名称登记，同时记录静态禁用项。
     * <p><b>注意：</b>重名工具直接抛 IllegalStateException 让应用启动失败，这是刻意的——工具名是模型侧的调用键，
     * 静默覆盖会让同名工具的行为在无人察觉时被替换；因此新增工具前务必确认名称全局唯一且上线后永不修改；
     * 注册只发生在本构造器内，运行期新增的 Tool Bean 不会被自动纳入，运行时变更只能走 setEnabled。
     *
     * @param toolProvider 工具 Bean 的提供者，按容器顺序遍历
     * @throws IllegalStateException 存在同名工具时抛出，导致启动失败
     */
    public ToolRegistry(ObjectProvider<Tool> toolProvider) {
        toolProvider.orderedStream().forEach(tool -> {
            ToolDescriptor descriptor = tool.descriptor();
            Tool previous = tools.putIfAbsent(descriptor.name(), tool);
            if (previous != null) {
                throw new IllegalStateException("工具名重复注册: " + descriptor.name());
            }
            if (!descriptor.enabled()) {
                disabled.add(descriptor.name());
            }
        });
        log.info("工具注册完成，共 {} 个: {}", tools.size(), tools.keySet());
    }

    /**
     * 按名称查找工具实现，未注册或名称为 null 时返回空 Optional。
     * <p><b>注意：</b>只查存在性、不判断启用状态，执行器必须先 resolve 再 isEnabled，否则被禁用的工具仍能被解析出来；
     * 名称来自模型输出，未做任何规范化（不去空格、不转小写），所以大小写不一致就是"工具不存在"。
     *
     * @param name 工具名，允许为 null
     * @return 命中的工具实现；未命中或入参为 null 时返回 Optional.empty()
     */
    public Optional<Tool> resolve(String name) {
        if (name == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(tools.get(name));
    }

    /**
     * 判断工具是否已注册且未被运行时禁用。
     * <p><b>注意：</b>未注册的工具同样返回 false，因此调用方拿 false 时无法区分"不存在"与"被禁用"，
     * 需要区分就先用 resolve 判断；启停状态保存在内存集合中，容器重启后回落到描述符里的静态 enabled。
     *
     * @param name 工具名，允许为 null
     * @return 已注册且启用返回 true，其余情况（含 null）返回 false
     */
    public boolean isEnabled(String name) {
        return tools.containsKey(name) && !disabled.contains(name);
    }

    /**
     * 输出全部工具描述符，并把运行时启停状态合并进 enabled 字段。
     * <p><b>注意：</b>每次调用都会新建列表与描述符，属于提示词装配的高频路径，工具数量增长时会有可观的对象分配；
     * 返回的是瞬时快照，其中 enabled 与描述符常量里的静态值不同，不要拿它去判断注册表的真实开关。
     *
     * @return 包含已禁用工具的描述符列表，顺序取决于 ConcurrentHashMap 的遍历顺序，不保证稳定
     */
    public List<ToolDescriptor> descriptors() {
        return tools.values().stream()
                .map(Tool::descriptor)
                .map(d -> d.withEnabled(!disabled.contains(d.name())))
                .toList();
    }

    /**
     * 只输出当前启用的工具描述符，供每轮提示词告诉模型"现在能调什么"。
     * <p><b>注意：</b>禁用工具必须在这里被滤掉，否则模型会持续调用一个必然被拒的工具，白耗一轮 token；
     * 但列表内容会在相邻两轮之间变化，模型侧行为随之改变，因此运营侧批量启停时要预期回答风格的波动。
     *
     * @return 已启用工具的描述符列表，可能为空但不会为 null
     */
    public List<ToolDescriptor> enabledDescriptors() {
        return descriptors().stream().filter(ToolDescriptor::enabled).toList();
    }

    /**
     * 运行时启停工具，仅改内存状态、不触碰描述符常量。
     * <p><b>注意：</b>状态只存在于本进程内存，重启或滚动发布会回落到代码里的初始值，需要持久化开关就必须另建存储；
     * 多实例部署时各节点状态互相独立，管理端看到"已禁用"不代表所有节点都已生效；
     * 禁用不会中断正在执行的调用，只影响之后通过启用校验的请求。
     *
     * @param name    工具名，必须与注册时完全一致
     * @param enabled true 启用，false 禁用
     * @throws com.myagent.common.BizException 工具未注册时抛出 notFound
     */
    public void setEnabled(String name, boolean enabled) {
        if (!tools.containsKey(name)) {
            throw com.myagent.common.BizException.notFound("工具不存在: " + name);
        }
        if (enabled) {
            disabled.remove(name);
        } else {
            disabled.add(name);
        }
        log.info("工具 {} 启停状态变更为 {}", name, enabled);
    }
}
