package com.myagent.core.tool.spi;

/**
 * 工具统一出参。displayText 是回填给模型的内容，必须控制在 token 预算内。
 */
public record ToolResult(
        boolean success,
        Object payload,
        String displayText,
        String errorCode,
        String errorMessage,
        boolean truncated,
        long latencyMs) {

    /**
     * 构造成功结果，错误字段留空、耗时由执行器后续回填。
     * <p><b>注意：</b>displayText 是回填给模型的内容，会被按 token 预算裁剪，不要把完整数据集塞进来；
     * 这里把耗时固定写成 0，真正的延迟由执行器在出口处补写。
     *
     * @param payload     结构化结果，供上层做二次加工，不直接进模型上下文
     * @param displayText 面向模型的自然语言摘要，null 时执行器会跳过裁剪
     * @return 成功态结果，错误码与错误信息均为 null
     */
    public static ToolResult ok(Object payload, String displayText) {
        return new ToolResult(true, payload, displayText, null, null, false, 0L);
    }

    /**
     * 构造失败结果，错误码取自 ToolErrorCode 枚举名。
     * <p><b>注意：</b>message 会原样回填给模型作为自我纠正线索，不能包含堆栈、SQL 片段、内网地址或密钥，
     * 否则等于把内部实现细节喂进了模型上下文；耗时留 0，交由执行器统一补写。
     *
     * @param code    错误码，决定执行器映射的审计状态与是否中断
     * @param message 面向模型的可读错误说明，建议同时给出纠正方向
     * @return 失败态结果，payload 与 displayText 均为 null
     */
    public static ToolResult fail(ToolErrorCode code, String message) {
        return new ToolResult(false, null, null, code.name(), message, false, 0L);
    }

    /**
     * 构造带耗时的失败结果，用于工具内部已经自行测量耗时的场景。
     * <p><b>注意：</b>手工传入的耗时不会被执行器覆盖，重复计时会让审计里的延迟翻倍；
     * 除非工具确实无法把异常外抛，否则应优先用两参版本，让执行器统一测量。
     *
     * @param code      错误码，决定审计状态映射
     * @param message   面向模型的可读错误说明，不得包含内部实现细节
     * @param latencyMs 已测得的耗时毫秒数
     * @return 失败态结果
     */
    public static ToolResult fail(ToolErrorCode code, String message, long latencyMs) {
        return new ToolResult(false, null, null, code.name(), message, false, latencyMs);
    }

    /**
     * 复制出一个替换了耗时的副本，供执行器在统一出口处补写延迟。
     * <p><b>注意：</b>record 不可变，本方法不修改原对象而是返回新实例，调用方必须使用返回值；
     * 传入负数会被原样保留，审计里就会出现负延迟，耗时只能来自测量值。
     *
     * @param value 耗时毫秒数，正常情况下为非负值
     * @return 其余字段不变、latencyMs 被替换的新结果
     */
    public ToolResult withLatency(long value) {
        return new ToolResult(success, payload, displayText, errorCode, errorMessage, truncated, value);
    }

    /**
     * 复制出一个把回填文本替换为裁剪版的副本，并标记已截断。
     * <p><b>注意：</b>只替换 displayText，payload 保持完整，所以截断不会影响结构化数据；
     * 但模型侧看到的已是残缺文本，回复里可能出现"内容不完整"，因此裁剪文案必须显式提示缩小查询范围。
     *
     * @param value          是否发生了截断，回填给模型时用于提示内容不完整
     * @param newDisplayText 裁剪后的文本，允许为 null
     * @return 其余字段不变、displayText 与 truncated 被替换的新结果
     */
    public ToolResult withTruncated(boolean value, String newDisplayText) {
        return new ToolResult(success, payload, newDisplayText, errorCode, errorMessage, value, latencyMs);
    }
}
