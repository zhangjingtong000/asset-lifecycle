package com.yuanhang.asset.common.ai;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * OpenAI 兼容协议客户端（DeepSeek 等端点），JDK 内置 HttpClient 实现，零第三方依赖。
 * base-url / model / key 环境变量名 / 超时 / max_tokens 均可在 application.yml 配置。
 * key 实时读取（每次调用 System.getenv），不在启动时缓存；读不到 = 无 key = 返回 null 走降级。
 * key 绝不写日志。reasoning 模型的 reasoning_content 字段忽略，只取 message.content。
 */
@Component
public class OpenAiCompatClient implements AiClient {

    private static final Logger log = LoggerFactory.getLogger(OpenAiCompatClient.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final String baseUrl;
    private final String model;
    private final String apiKeyEnv;
    private final Duration timeout;
    private final int maxTokens;

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    public OpenAiCompatClient(@Value("${app.ai.base-url:https://api.deepseek.com}") String baseUrl,
                              @Value("${app.ai.model:" + AiModels.DEFAULT_MODEL + "}") String model,
                              @Value("${app.ai.api-key-env:DEEPSEEK_API_KEY}") String apiKeyEnv,
                              @Value("${app.ai.timeout-seconds:30}") int timeoutSeconds,
                              @Value("${app.ai.max-tokens:1024}") int maxTokens) {
        if (!AiModels.isSupported(model)) {
            // 不 fail-fast：base-url 可指向任意 OpenAI 兼容端点，允许自定义模型名，
            // 但 DeepSeek 官方端点配错名字只会 404 后被降级链静默吞掉，这里留一条告警。
            log.warn("app.ai.model={} 不在已知模型名白名单 {} 内，调用可能 404 并静默降级",
                    model, AiModels.SUPPORTED);
        }
        this.baseUrl = baseUrl.replaceAll("/+$", "");
        this.model = model;
        this.apiKeyEnv = apiKeyEnv;
        this.timeout = Duration.ofSeconds(timeoutSeconds);
        this.maxTokens = maxTokens;
    }

    @Override
    public String chat(String systemPrompt, String userMsg) {
        String apiKey = System.getenv(apiKeyEnv);
        if (apiKey == null || apiKey.isBlank()) {
            return null; // 无 key = 走降级，不是错误
        }
        try {
            Map<String, Object> body = Map.of(
                    "model", model,
                    "messages", List.of(
                            Map.of("role", "system", "content", systemPrompt),
                            Map.of("role", "user", "content", userMsg)),
                    "max_tokens", maxTokens);
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(baseUrl + "/chat/completions"))
                    .timeout(timeout)
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + apiKey)
                    .POST(HttpRequest.BodyPublishers.ofString(MAPPER.writeValueAsString(body)))
                    .build();
            HttpResponse<String> resp = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() != 200) {
                log.warn("AI 通道响应异常 status={}（走降级）", resp.statusCode());
                return null;
            }
            JsonNode content = MAPPER.readTree(resp.body())
                    .path("choices").path(0).path("message").path("content");
            return content.isMissingNode() ? null : content.asText();
        } catch (Exception e) {
            log.warn("AI 通道调用失败（走降级）：{}", e.getClass().getSimpleName());
            return null;
        }
    }
}
