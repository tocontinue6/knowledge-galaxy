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
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 阿里云百炼（OpenAI 兼容）Embedding 真实实现。
 * text-embedding-v4 单次请求最多 10 条（超出会返回 batch size invalid），内部按 10 条切分；
 * 维度写入即锁定，变更需全量重建。
 */
public class BailianEmbeddingClient implements EmbeddingClient {

    private static final Logger log = LoggerFactory.getLogger(BailianEmbeddingClient.class);
    private static final int MAX_BATCH_SIZE = 10;

    private final ModelProperties properties;
    private final HttpClient httpClient;

    public BailianEmbeddingClient(ModelProperties properties) {
        this.properties = properties;
        if (properties.getApiKey() == null || properties.getApiKey().isBlank()) {
            throw new IllegalStateException("MODEL_PROVIDER=bailian 但 MODEL_API_KEY 为空");
        }
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(properties.getTimeoutMs()))
                .build();
    }

    @Override
    public float[] embed(String text) {
        return embedBatch(List.of(text == null ? "" : text)).get(0);
    }

    @Override
    public List<float[]> embedBatch(List<String> texts) {
        List<float[]> result = new ArrayList<>(texts.size());
        for (int start = 0; start < texts.size(); start += MAX_BATCH_SIZE) {
            int end = Math.min(start + MAX_BATCH_SIZE, texts.size());
            result.addAll(requestBatch(texts.subList(start, end)));
        }
        return result;
    }

    @Override
    public int dimension() {
        return properties.getEmbeddingDim();
    }

    @Override
    public String modelName() {
        return properties.getEmbeddingModel();
    }

    private List<float[]> requestBatch(List<String> batch) {
        RuntimeException lastError = null;
        for (int attempt = 1; attempt <= 2; attempt++) {
            try {
                return callOnce(batch);
            } catch (RuntimeException ex) {
                lastError = ex;
                log.warn("Embedding 调用失败，第 {} 次尝试：{}", attempt, ex.getMessage());
            }
        }
        throw new BusinessException(ResultCode.MODEL_CALL_FAILED,
                lastError == null ? "Embedding 调用失败" : lastError.getMessage());
    }

    private List<float[]> callOnce(List<String> batch) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", properties.getEmbeddingModel());
        body.put("input", batch);
        body.put("dimensions", properties.getEmbeddingDim());
        body.put("encoding_format", "float");

        String base = properties.getBaseUrl().replaceAll("/+$", "");
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(base + "/embeddings"))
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
            Object data = parsed == null ? null : parsed.get("data");
            if (!(data instanceof List<?> list) || list.isEmpty()) {
                throw new IllegalStateException("响应缺少 data");
            }
            List<float[]> vectors = new ArrayList<>(list.size());
            for (Object item : list) {
                if (!(item instanceof Map<?, ?> row) || !(row.get("embedding") instanceof List<?> values)) {
                    throw new IllegalStateException("响应结构异常");
                }
                float[] vector = new float[values.size()];
                for (int i = 0; i < values.size(); i++) {
                    Object value = values.get(i);
                    if (!(value instanceof Number number)) {
                        throw new IllegalStateException("向量元素非数值");
                    }
                    vector[i] = number.floatValue();
                }
                if (vector.length != properties.getEmbeddingDim()) {
                    throw new IllegalStateException("向量维度不符：期望 " + properties.getEmbeddingDim()
                            + "，实际 " + vector.length);
                }
                vectors.add(vector);
            }
            if (vectors.size() != batch.size()) {
                throw new IllegalStateException("向量条数与输入不匹配");
            }
            return vectors;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Embedding 调用被中断", ex);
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
