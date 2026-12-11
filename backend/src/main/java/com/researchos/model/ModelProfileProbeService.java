package com.researchos.model;

import com.researchos.common.util.JsonUtils;
import com.researchos.model.dto.ModelProfileDraftTestRequest;
import com.researchos.model.dto.ModelProfileDraftTestResponse;
import com.researchos.model.dto.ModelProfileModelsRequest;
import com.researchos.model.dto.ModelProfileModelsResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 模型供应商探针：保存前的草稿连通性测试与模型列表拉取。
 * 只复用现有 OpenAI 兼容客户端，不新增 HTTP 协议实现；响应与日志均不返回密钥。
 */
@Service
public class ModelProfileProbeService {

    private static final Logger log = LoggerFactory.getLogger(ModelProfileProbeService.class);
    private static final int PROBE_TIMEOUT_MS = 30_000;
    private static final int MODELS_TIMEOUT_SECONDS = 15;
    private static final int MAX_MODELS = 500;
    private static final String TEST_SYSTEM = "你是连通性测试助手，只回复 OK。";
    private static final Pattern HTTP_STATUS = Pattern.compile("HTTP\\s+(\\d{3})");

    private final ModelProfileService profileService;
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofMillis(PROBE_TIMEOUT_MS))
            .build();

    public ModelProfileProbeService(ModelProfileService profileService) {
        this.profileService = profileService;
    }

    /**
     * 保存前测试：mock 直接通过；真实供应商走一次最小对话调用。
     * 失败也返回结构化结果，前端据此展示 HTTP 状态、错误摘要与排查建议。
     */
    public ModelProfileDraftTestResponse draftTest(Long userId, ModelProfileDraftTestRequest request) {
        String provider = normalize(request.provider());
        String modelName = request.modelName() == null ? "" : request.modelName().trim();
        if ("mock".equals(provider)) {
            return new ModelProfileDraftTestResponse(true, 0L, modelName,
                    "mock 离线模型无需连通网络", null, null, List.of());
        }
        KeyResolution key = resolveKey(userId, request.apiKey(), request.profileId());
        if (key.error() != null) {
            return failure(modelName, null, key.error(), List.of("填写 API Key 后重试"));
        }
        String baseUrl = request.baseUrl() == null ? "" : request.baseUrl().trim();
        if (!baseUrl.startsWith("http://") && !baseUrl.startsWith("https://")) {
            return failure(modelName, null, "请求地址必须以 http(s) 开头",
                    List.of("例如：https://api.openai.com/v1"));
        }

        ModelProperties properties = new ModelProperties();
        properties.setProvider(provider);
        properties.setBaseUrl(baseUrl);
        properties.setChatModel(modelName);
        properties.setApiKey(key.value());
        properties.setTimeoutMs(PROBE_TIMEOUT_MS);
        if (request.maxTokens() != null && request.maxTokens() > 0) {
            properties.setMaxTokens(request.maxTokens());
        }

        long startedAt = System.currentTimeMillis();
        try {
            ModelClient client = new BailianModelClient(properties);
            String reply = client.complete(TEST_SYSTEM, "ping");
            long latency = System.currentTimeMillis() - startedAt;
            String answer = reply == null ? "" : reply.substring(0, Math.min(reply.length(), 120));
            log.info("草稿连通性测试成功 userId={} provider={} model={} latency={}ms",
                    userId, provider, modelName, latency);
            return new ModelProfileDraftTestResponse(true, latency, modelName, answer,
                    null, null, List.of("测试通过，可以保存该档案"));
        } catch (RuntimeException ex) {
            String message = describe(ex);
            Integer status = httpStatus(message);
            String summary = sanitize(message, key.value());
            log.warn("草稿连通性测试失败 userId={} provider={} model={} status={} cause={}",
                    userId, provider, modelName, status, summary);
            return failure(modelName, status, summary, suggestions(status, summary));
        }
    }

    /**
     * 拉取供应商模型列表：兼容 OpenAI 的 data[].id 与部分供应商的 models[].name。
     * 失败不抛异常，返回可读原因，前端继续允许手填模型 ID。
     */
    public ModelProfileModelsResponse availableModels(Long userId, ModelProfileModelsRequest request) {
        String baseUrl = request.baseUrl() == null ? "" : request.baseUrl().trim();
        if (!baseUrl.startsWith("http://") && !baseUrl.startsWith("https://")) {
            return new ModelProfileModelsResponse(List.of(), "请先填写 http(s) 开头的请求地址");
        }
        KeyResolution key = resolveKey(userId, request.apiKey(), request.profileId());
        if (key.error() != null) {
            return new ModelProfileModelsResponse(List.of(), key.error());
        }
        String endpoint = modelsEndpoint(baseUrl);
        HttpRequest httpRequest = HttpRequest.newBuilder()
                .uri(URI.create(endpoint))
                .timeout(Duration.ofSeconds(MODELS_TIMEOUT_SECONDS))
                .header("Authorization", "Bearer " + key.value())
                .header("Accept", "application/json")
                .GET()
                .build();
        try {
            HttpResponse<String> response = httpClient.send(httpRequest,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() / 100 != 2) {
                String detail = sanitize(truncate(response.body(), 160), key.value());
                return new ModelProfileModelsResponse(List.of(),
                        "HTTP " + response.statusCode() + "：" + statusHint(response.statusCode())
                                + (detail.isBlank() ? "" : "（" + detail + "）"));
            }
            List<String> models = parseModels(response.body());
            if (models.isEmpty()) {
                return new ModelProfileModelsResponse(List.of(),
                        "供应商未返回模型列表，请继续手填模型 ID");
            }
            log.info("拉取模型列表成功 userId={} endpoint={} count={}", userId, endpoint, models.size());
            return new ModelProfileModelsResponse(models, "已拉取 " + models.size() + " 个模型");
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return new ModelProfileModelsResponse(List.of(), "拉取模型列表被中断，请重试");
        } catch (java.io.IOException ex) {
            String summary = sanitize(describe(ex), key.value());
            log.warn("拉取模型列表网络失败 userId={} endpoint={} cause={}", userId, endpoint, summary);
            return new ModelProfileModelsResponse(List.of(), "拉取模型列表失败：" + summary);
        } catch (RuntimeException ex) {
            String summary = sanitize(describe(ex), key.value());
            log.warn("拉取模型列表失败 userId={} endpoint={} cause={}", userId, endpoint, summary);
            return new ModelProfileModelsResponse(List.of(), "拉取模型列表失败：" + summary);
        }
    }

    private KeyResolution resolveKey(Long userId, String apiKey, Long profileId) {
        String trimmed = apiKey == null ? "" : apiKey.trim();
        if (!trimmed.isEmpty()) {
            return new KeyResolution(trimmed, null);
        }
        if (profileId == null) {
            return new KeyResolution(null, "请先填写 API Key");
        }
        String saved = profileService.decryptApiKey(userId, profileId);
        if (saved == null || saved.isBlank()) {
            return new KeyResolution(null, "该档案尚未保存可用密钥，请重新填写");
        }
        return new KeyResolution(saved, null);
    }

    private ModelProfileDraftTestResponse failure(String modelName, Integer httpStatus,
                                                  String summary, List<String> suggestions) {
        return new ModelProfileDraftTestResponse(false, 0L, modelName, null, httpStatus,
                summary, suggestions);
    }

    private List<String> suggestions(Integer status, String message) {
        List<String> suggestions = new ArrayList<>();
        if (status != null) {
            if (status == 401 || status == 403) {
                suggestions.add("检查 API Key 是否正确、是否具备该模型权限");
            } else if (status == 404) {
                suggestions.add("核对请求地址与模型 ID 是否匹配");
            } else if (status == 429) {
                suggestions.add("触发供应商限流，请稍后重试或更换模型");
            } else if (status >= 500) {
                suggestions.add("供应商服务异常，请稍后重试");
            }
        } else if (message != null && (message.contains("timeout") || message.contains("timed out")
                || message.contains("Connect") || message.contains("UnknownHost"))) {
            suggestions.add("检查网络、BaseURL 是否可达，或是否需要代理");
        }
        suggestions.add("确认 BaseURL、模型 ID 与供应商文档一致");
        suggestions.add("确认 Key 已开通对应模型且额度充足");
        return suggestions;
    }

    private Integer httpStatus(String message) {
        Matcher matcher = HTTP_STATUS.matcher(message == null ? "" : message);
        return matcher.find() ? Integer.valueOf(matcher.group(1)) : null;
    }

    private String statusHint(int status) {
        if (status == 401 || status == 403) {
            return "密钥无效或无权限";
        }
        if (status == 404) {
            return "端点不存在";
        }
        if (status == 429) {
            return "触发限流或额度不足";
        }
        if (status >= 500) {
            return "供应商服务异常";
        }
        return "请求失败";
    }

    private List<String> parseModels(String body) {
        Map<?, ?> parsed = JsonUtils.fromJson(body, Map.class);
        if (parsed == null) {
            return List.of();
        }
        Set<String> ids = new TreeSet<>();
        collectModels(parsed.get("data"), ids);
        collectModels(parsed.get("models"), ids);
        return ids.stream().limit(MAX_MODELS).toList();
    }

    private void collectModels(Object node, Set<String> ids) {
        if (!(node instanceof List<?> list)) {
            return;
        }
        for (Object item : list) {
            if (item instanceof String text && !text.isBlank()) {
                ids.add(text.trim());
            } else if (item instanceof Map<?, ?> map) {
                Object id = map.get("id");
                Object name = map.get("name");
                if (id != null && !String.valueOf(id).isBlank()) {
                    ids.add(String.valueOf(id).trim());
                } else if (name != null && !String.valueOf(name).isBlank()) {
                    ids.add(String.valueOf(name).trim());
                }
            }
        }
    }

    private String modelsEndpoint(String baseUrl) {
        String base = baseUrl.replaceAll("/+$", "");
        if (base.endsWith("/chat/completions")) {
            base = base.substring(0, base.length() - "/chat/completions".length());
        }
        if (base.endsWith("/models")) {
            return base;
        }
        return base + "/models";
    }

    /** 部分底层异常 message 为空，向上找 cause，至少给出异常类型便于排查 */
    private String describe(Throwable ex) {
        Throwable current = ex;
        while (current != null) {
            String message = current.getMessage();
            if (message != null && !message.isBlank()) {
                return message;
            }
            current = current.getCause();
        }
        return ex.getClass().getSimpleName();
    }

    private String sanitize(String text, String apiKey) {
        String value = text == null ? "" : text;
        if (apiKey != null && !apiKey.isBlank()) {
            value = value.replace(apiKey, "***");
        }
        value = value.replaceAll("(?i)Bearer\\s+\\S+", "Bearer ***");
        return truncate(value, 200);
    }

    private String truncate(String text, int max) {
        if (text == null) {
            return "";
        }
        return text.length() > max ? text.substring(0, max) : text;
    }

    private String normalize(String provider) {
        String value = provider == null ? "openai-compatible" : provider.trim();
        return value.isEmpty() ? "openai-compatible" : value.toLowerCase();
    }

    private record KeyResolution(String value, String error) {
    }
}
