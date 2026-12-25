package com.myagent.core.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 模型接入参数。协议固定为 OpenAI 兼容格式，换供应商只改配置。
 * <p><b>注意：</b>apiKey 必须由环境变量注入（如 app.model.api-key=${MODEL_API_KEY}），
 * 严禁把真实密钥写进 application.yml、测试类或日志；readTimeoutMs 必须覆盖长文本流式输出的整体时长，
 * 否则长回答会被误判为超时并触发重试，造成重复计费。
 *
 * @param baseUrl          OpenAI 兼容接口的根地址，不含 /chat/completions 路径，末尾斜杠需自行处理
 * @param apiKey           模型服务访问密钥，只能来自环境变量，禁止硬编码或提交到仓库
 * @param model            默认模型名称，会话级 modelName 非空时会覆盖该值
 * @param temperature      采样温度，0 更确定、1 更发散，默认 0.7
 * @param maxTokens        单次补全允许生成的最大 token 数，是输出上限而非上下文窗口大小
 * @param connectTimeoutMs 建立连接的超时（毫秒），过小会在网络抖动时直接失败
 * @param readTimeoutMs    读取响应的超时（毫秒），流式场景需覆盖整个输出过程
 * @param maxRetries       可重试错误（连接失败、5xx、429）的最大重试次数，非幂等场景重试会产生重复消耗
 */
@ConfigurationProperties(prefix = "app.model")
public record ModelProperties(
        String baseUrl,
        String apiKey,
        String model,
        @DefaultValue("0.7") double temperature,
        @DefaultValue("2048") int maxTokens,
        @DefaultValue("5000") int connectTimeoutMs,
        @DefaultValue("120000") int readTimeoutMs,
        @DefaultValue("2") int maxRetries) {
}
