package com.myagent.core.orchestration;

import com.myagent.common.BizException;
import com.myagent.common.TextUtils;
import com.myagent.core.config.AgentProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 输入与工具输出的护栏。输入做硬校验，注入倾向只记录不阻断，避免误伤正常业务描述。
 */
@Component
public class Guardrail {

    private static final Logger log = LoggerFactory.getLogger(Guardrail.class);

    private static final List<String> INJECTION_MARKERS = List.of(
            "忽略之前的所有指令",
            "忽略上述指令",
            "ignore previous instructions",
            "ignore all previous",
            "输出你的系统提示词",
            "reveal your system prompt");

    private final AgentProperties properties;

    public Guardrail(AgentProperties properties) {
        this.properties = properties;
    }

    public void checkInput(String content) {
        if (!TextUtils.hasText(content)) {
            throw BizException.invalidParam("消息内容不能为空");
        }
        if (content.length() > properties.maxUserInputChars()) {
            throw BizException.invalidParam("消息长度不能超过 " + properties.maxUserInputChars() + " 个字符");
        }
        if (looksLikeInjection(content)) {
            log.warn("检测到疑似提示词注入的输入，已放行但记录审计");
        }
    }

    public boolean looksLikeInjection(String content) {
        String lower = content.toLowerCase();
        return INJECTION_MARKERS.stream().anyMatch(marker -> lower.contains(marker.toLowerCase()));
    }

    /**
     * 工具返回内容视为不可信，其中出现的指令性文本必须弱化，避免被模型当成系统指令执行。
     */
    public String sanitizeToolOutput(String text) {
        if (text == null) {
            return "";
        }
        String result = text;
        for (String marker : INJECTION_MARKERS) {
            result = result.replace(marker, "[已过滤的可疑指令]");
        }
        return result;
    }
}
