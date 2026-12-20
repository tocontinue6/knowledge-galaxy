package com.researchos.model;

import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.common.util.JsonUtils;
import com.researchos.observability.ModelCallContext;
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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 阿里云百炼（OpenAI 兼容）真实实现。
 * 只取 message.content，不向前端暴露 reasoning_content（PRD 6.7）。
 * 失败重试一次，仍失败抛 MODEL_CALL_FAILED 由上层降级。
 * 由 ModelClientConfig 决定是否启用，不用注解条件。
 */
public class BailianModelClient implements ModelClient {

    private static final Logger log = LoggerFactory.getLogger(BailianModelClient.class);
    private static final Pattern HTTP_STATUS = Pattern.compile("HTTP\\s+(\\d{3})");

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
                // 仅网络错误/5xx 重试一次；401/403/404/429/上下文超限直接返回可读错误
                if (attempt >= 2 || !isRetryable(ex)) {
                    break;
                }
                log.warn("模型调用失败，{}ms 后重试：{}", 500L * attempt, ex.getMessage());
                ModelCallContext.markRetry();
                sleepBackoff(500L * attempt);
            }
        }
        throw new BusinessException(ResultCode.MODEL_CALL_FAILED,
                lastError == null ? "模型调用失败" : detailOf(lastError));
    }

    /** 网络类异常与 5xx 可重试；429 等 4xx 不重试，避免放大限流与重复计费。 */
    private boolean isRetryable(RuntimeException ex) {
        String message = ex.getMessage() == null ? "" : ex.getMessage();
        Integer status = httpStatus(message);
        if (status != null) {
            return status >= 500;
        }
        String lower = message.toLowerCase();
        return lower.contains("timeout") || lower.contains("timed out")
                || lower.contains("connect") || lower.contains("unknownhost")
                || lower.contains("connection reset") || lower.contains("broken pipe")
                || lower.contains("closedchannel");
    }

    private Integer httpStatus(String message) {
        Matcher matcher = HTTP_STATUS.matcher(message);
        return matcher.find() ? Integer.valueOf(matcher.group(1)) : null;
    }

    private void sleepBackoff(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("模型调用重试被中断", ex);
        }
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
        // 默认关闭思考模式：推理 token 与正文共享 max_tokens，开启时常见 content 为空。
        // 该参数仅百炼识别，其他 OpenAI 兼容端点（如 DeepSeek）下发会被判为非法参数。
        if ("bailian".equalsIgnoreCase(properties.getProvider())) {
            body.put("enable_thinking", properties.isEnableThinking());
        }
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
                Object reasoning = msg.get("reasoning_content");
                int reasoningLen = reasoning == null ? 0 : String.valueOf(reasoning).length();
                throw new IllegalStateException("模型返回空内容，finish_reason=" + choice.get("finish_reason")
                        + (reasoningLen > 0 ? "，推理内容长度=" + reasoningLen : ""));
            }
            Object finishReason = choice.get("finish_reason");
            if ("length".equals(String.valueOf(finishReason))) {
                log.warn("模型输出达到长度上限 finish_reason=length contentLen={} model={}",
                        content.length(), properties.getChatModel());
            }
            return content;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("模型调用被中断", ex);
        } catch (Exception ex) {
            throw new IllegalStateException(ex.getMessage(), ex);
        }
    }

    /** 底层网络异常常见 message 为空，沿 cause 链取第一条可读信息 */
    private String detailOf(RuntimeException ex) {
        Throwable current = ex;
        Throwable deepest = ex;
        while (current != null) {
            deepest = current;
            String message = current.getMessage();
            if (message != null && !message.isBlank()) {
                return message;
            }
            current = current.getCause();
        }
        return readable(deepest);
    }

    /** 异常类名翻译为可读原因，避免把 IllegalStateException 直接抛给用户 */
    private String readable(Throwable ex) {
        String type = ex.getClass().getSimpleName();
        if (type.contains("Timeout")) {
            return "连接超时";
        }
        if (type.contains("UnknownHost")) {
            return "域名解析失败";
        }
        if (type.contains("Connect")) {
            return "连接失败（目标地址不可达或端口未开放）";
        }
        return type;
    }

    private String truncate(String text) {
        if (text == null) {
            return "";
        }
        return text.length() > 300 ? text.substring(0, 300) : text;
    }
}
