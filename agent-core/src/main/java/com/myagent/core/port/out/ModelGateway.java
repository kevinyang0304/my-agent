package com.myagent.core.port.out;

import com.myagent.core.model.ModelRequest;
import com.myagent.core.model.ModelResult;

import java.util.function.Consumer;

/**
 * 模型出站端口。实现必须兼容 OpenAI 协议，文本增量实时回调，工具调用在流结束时聚合返回。
 */
public interface ModelGateway {

    ModelResult stream(ModelRequest request, Consumer<String> onTextDelta);
}
