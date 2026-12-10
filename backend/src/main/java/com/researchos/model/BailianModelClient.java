package com.researchos.model;

import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.common.util.JsonUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 阿里云百炼（OpenAI 兼容）真实实现。
 * 只取 message.content，不向前端暴露 reasoning_content（PRD 6.7）。
 * 失败重试一次，仍失败抛 MODEL_CALL_FAILED 由上层降级。
 * 由 ModelClientConfig 决定是否启用，不用注解条件。
 */
public class BailianModelClient implements ModelClient {

    private static final Logger log = LoggerFactory.getLogger(BailianModelClient.class);

    private final ModelProperties properties;
    private final HttpClient httpClient;

    public BailianModelClient(ModelProperties properties) {
        this.properties = properties;
        if (properties.getApiKey() == null || properties.getApiKey().isBlank()) {
            throw new IllegalStateException("MODEL_PROVIDER=bailian 但 MODEL_API_KEY 为空");
        }
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(properties.getTimeoutMs()))
                .build();
    }

    @Override
    public String complete(String systemPrompt, String userPrompt) {
        RuntimeException lastError = null;
        for (int attempt = 1; attempt <= 2; attempt++) {
            try {
                return callOnce(systemPrompt, userPrompt);
            } catch (RuntimeException ex) {
                lastError = ex;
                log.warn("模型调用失败，第 {} 次尝试：{}", attempt, ex.getMessage());
            }
        }
        throw new BusinessException(ResultCode.MODEL_CALL_FAILED,
                lastError == null ? "模型调用失败" : lastError.getMessage());
    }

    private String callOnce(String systemPrompt, String userPrompt) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", properties.getChatModel());
        body.put("temperature", 0.2);
        body.put("stream", false);
        // 结构化摘要/多文献比较输出较长，显式放宽输出上限，避免 JSON 被截断导致 PARTIAL
        if (properties.getMaxTokens() > 0) {
            body.put("max_tokens", properties.getMaxTokens());
        }
        // 默认关闭思考模式：推理 token 与正文共享 max_tokens，开启时常见 content 为空
        body.put("enable_thinking", properties.isEnableThinking());
        body.put("messages", List.of(
                Map.of("role", "system", "content", systemPrompt),
                Map.of("role", "user", "content", userPrompt)));

        String base = properties.getBaseUrl().replaceAll("/+$", "");
        // 支持「完整 URL」：用户直接填写到 /chat/completions 时不再重复拼接
        String endpoint = base.endsWith("/chat/completions") ? base : base + "/chat/completions";
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(endpoint))
                .timeout(Duration.ofMillis(properties.getTimeoutMs()))
                .header("Content-Type", "application/json; charset=utf-8")
                .header("Authorization", "Bearer " + properties.getApiKey())
                .POST(HttpRequest.BodyPublishers.ofString(JsonUtils.toJson(body), StandardCharsets.UTF_8))
                .build();
        try {
            HttpResponse<String> response = httpClient.send(request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() / 100 != 2) {
                throw new IllegalStateException("HTTP " + response.statusCode() + " " + truncate(response.body()));
            }
            Map<?, ?> parsed = JsonUtils.fromJson(response.body(), Map.class);
            Object choices = parsed == null ? null : parsed.get("choices");
            if (!(choices instanceof List<?> list) || list.isEmpty()) {
                throw new IllegalStateException("响应缺少 choices");
            }
            Object first = list.get(0);
            if (!(first instanceof Map<?, ?> choice)) {
                throw new IllegalStateException("响应结构异常");
            }
            Object message = choice.get("message");
            if (!(message instanceof Map<?, ?> msg) || msg.get("content") == null) {
                throw new IllegalStateException("响应缺少 content");
            }
            String content = String.valueOf(msg.get("content"));
            if (content.isBlank()) {
                throw new IllegalStateException("模型返回空内容，finish_reason=" + choice.get("finish_reason"));
            }
            return content;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("模型调用被中断", ex);
        } catch (Exception ex) {
            throw new IllegalStateException(ex.getMessage(), ex);
        }
    }

    private String truncate(String text) {
        if (text == null) {
            return "";
        }
        return text.length() > 300 ? text.substring(0, 300) : text;
    }
}
