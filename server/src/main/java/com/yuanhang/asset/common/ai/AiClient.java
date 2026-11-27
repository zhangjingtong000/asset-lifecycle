package com.yuanhang.asset.common.ai;

/**
 * 防御性 AI 层 SPI：大模型对话客户端。
 * 返回 null 表示通道不可用（未配置 key / 网络失败 / 响应异常），
 * 调用方据此走降级链——AI 通道不抛业务异常、不引入新错误码。
 */
public interface AiClient {

    /**
     * @param systemPrompt 系统指令（意图解析约束）
     * @param userMsg      用户消息（只进数据区，不进指令区）
     * @return 模型回复正文；通道不可用时返回 null
     */
    String chat(String systemPrompt, String userMsg);
}
