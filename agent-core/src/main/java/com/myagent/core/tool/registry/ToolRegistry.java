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

    public Optional<Tool> resolve(String name) {
        if (name == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(tools.get(name));
    }

    public boolean isEnabled(String name) {
        return tools.containsKey(name) && !disabled.contains(name);
    }

    public List<ToolDescriptor> descriptors() {
        return tools.values().stream()
                .map(Tool::descriptor)
                .map(d -> d.withEnabled(!disabled.contains(d.name())))
                .toList();
    }

    public List<ToolDescriptor> enabledDescriptors() {
        return descriptors().stream().filter(ToolDescriptor::enabled).toList();
    }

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
