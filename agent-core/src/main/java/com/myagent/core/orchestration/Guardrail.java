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

    /**
     * 绑定编排配置，长度阈值在每次校验时从配置读取。
     * <p><b>注意：</b>properties 是 @ConfigurationProperties 绑定的记录，进程内共享同一实例，
     * 本类刻意不缓存 maxUserInputChars，避免配置刷新后仍用旧阈值。
     *
     * @param properties 编排参数，提供 maxUserInputChars 等校验阈值
     */
    public Guardrail(AgentProperties properties) {
        this.properties = properties;
    }

    /**
     * 校验用户输入的合法性，是进入模型之前的第一道闸门。
     * 空值与超长属于硬拒绝，疑似注入只记审计日志不阻断。
     * <p><b>注意：</b>长度按 UTF-16 char 计数并直接抛 INVALID_PARAM，前端需做同样的预校验，
     * 否则用户只会看到一次没有提示价值的失败；注入检测只记日志是刻意设计——"忽略上述指令"这类措辞
     * 在正常业务描述中也会出现，阻断会误伤，真正的防线是系统提示词约束与工具权限。
     *
     * @param content 待校验的用户输入，null、空串或纯空白都视为非法
     * @throws BizException 内容为空或超过 maxUserInputChars 时抛出，错误码为 INVALID_PARAM
     */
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

    /**
     * 用内置关键词表做粗粒度的提示词注入识别，结果仅作为审计信号。
     * <p><b>注意：</b>content 为 null 会抛 NPE，调用方必须先判空；匹配方式是转小写后的 contains，
     * 换个同义句、插入不可见字符或改用全角形式即可绕过，所以返回值只能当参考，不能作为安全结论。
     *
     * @param content 待检测文本，不能为 null
     * @return 命中任一注入关键词返回 true，否则 false
     */
    public boolean looksLikeInjection(String content) {
        String lower = content.toLowerCase();
        return INJECTION_MARKERS.stream().anyMatch(marker -> lower.contains(marker.toLowerCase()));
    }

    /**
     * 工具返回内容视为不可信，其中出现的指令性文本必须弱化，避免被模型当成系统指令执行。
     * <p><b>注意：</b>这里是定点字符串替换，大小写变体、全角写法、拆字插入都能绕过，
     * 它只是纵深防御的一层，不能替代工具侧的最小权限与输出截断；替换会改变原文长度与内容，
     * 清洗后的文本只能用于回填模型，不能拿去和原始数据做精确比对。
     *
     * @param text 工具返回的展示文本，允许为 null
     * @return 替换过可疑指令的文本；入参为 null 时返回空串而不是 null，调用方可直接拼接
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
