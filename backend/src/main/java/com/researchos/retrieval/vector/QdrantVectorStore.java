package com.researchos.retrieval.vector;

import com.researchos.common.util.JsonUtils;
import com.researchos.literature.PaperChunk;
import com.researchos.retrieval.mapper.RetrievalMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestClient;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Qdrant 向量存储：通过 REST 接口写入与检索向量，集合为余弦距离。
 * Qdrant 不可用时自动回退到本地扫描实现，保证检索链路不中断（降级告警 60 秒最多一次）。
 * 检索结果会按 chunk 主键回查数据库，过滤已删除分块并补齐最新文本，避免向量点残留污染。
 */
@Component
@ConditionalOnProperty(name = "app.vector.provider", havingValue = "qdrant")
public class QdrantVectorStore extends LocalVectorStore {

    private static final Logger log = LoggerFactory.getLogger(QdrantVectorStore.class);
    private static final long WARN_INTERVAL_MS = 60_000L;

    private final RetrievalMapper retrievalMapper;
    private final VectorProperties properties;
    private final RestClient client;
    private final AtomicBoolean collectionReady = new AtomicBoolean(false);
    private final AtomicLong lastWarnAt = new AtomicLong(0L);

    public QdrantVectorStore(RetrievalMapper retrievalMapper, VectorProperties properties,
                             RestClient.Builder builder) {
        super(retrievalMapper, properties);
        this.retrievalMapper = retrievalMapper;
        this.properties = properties;
        int timeoutMs = (int) Math.max(properties.getTimeoutMs(), 200);
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(timeoutMs);
        factory.setReadTimeout(timeoutMs);
        this.client = builder.clone()
                .baseUrl(properties.getQdrantUrl())
                .requestFactory(factory)
                .build();
    }

    @Override
    public List<ScoredChunk> search(Long projectId, float[] queryVector, int limit) {
        if (queryVector == null || limit <= 0) {
            return List.of();
        }
        try {
            ensureCollection(queryVector.length);
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("vector", toList(queryVector));
            body.put("limit", limit);
            body.put("with_payload", true);
            body.put("filter", Map.of("must", List.of(
                    Map.of("key", "projectId", "match", Map.of("value", projectId)))));
            String raw = client.post()
                    .uri("/collections/{collection}/points/search", properties.getCollection())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(JsonUtils.toJson(body))
                    .retrieve()
                    .body(String.class);
            return mergeWithDatabase(projectId, parseHits(raw), limit);
        } catch (RuntimeException ex) {
            warnFallback(ex);
            return super.search(projectId, queryVector, limit);
        }
    }

    @Override
    public void upsert(Long projectId, PaperChunk chunk, float[] vector) {
        if (chunk == null || chunk.getId() == null || vector == null) {
            return;
        }
        try {
            ensureCollection(vector.length);
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("projectId", projectId);
            payload.put("chunkId", chunk.getId());
            payload.put("paperId", chunk.getPaperId());
            payload.put("pageNumber", chunk.getPageNumber());
            payload.put("sectionTitle", chunk.getSectionTitle());
            payload.put("chunkText", chunk.getChunkText());
            Map<String, Object> point = new LinkedHashMap<>();
            point.put("id", chunk.getId());
            point.put("vector", toList(vector));
            point.put("payload", payload);
            client.put()
                    .uri("/collections/{collection}/points?wait=false", properties.getCollection())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(JsonUtils.toJson(Map.of("points", List.of(point))))
                    .retrieve()
                    .toBodilessEntity();
        } catch (RuntimeException ex) {
            // 写入失败不影响主链路：数据库仍是向量主存储，检索会回退本地扫描
            warnFallback(ex);
        }
    }

    private void ensureCollection(int dimension) {
        if (collectionReady.get()) {
            return;
        }
        synchronized (this) {
            if (collectionReady.get()) {
                return;
            }
            int size = dimension > 0 ? dimension : Math.max(properties.getDimension(), 1);
            try {
                client.put()
                        .uri("/collections/{collection}", properties.getCollection())
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(JsonUtils.toJson(Map.of("vectors",
                                Map.of("size", size, "distance", "Cosine"))))
                        .retrieve()
                        .toBodilessEntity();
                collectionReady.set(true);
            } catch (HttpStatusCodeException ex) {
                if (collectionExists()) {
                    collectionReady.set(true);
                    return;
                }
                throw ex;
            }
        }
    }

    private boolean collectionExists() {
        try {
            client.get()
                    .uri("/collections/{collection}", properties.getCollection())
                    .retrieve()
                    .toBodilessEntity();
            return true;
        } catch (RuntimeException ex) {
            return false;
        }
    }

    private List<ScoredChunk> parseHits(String raw) {
        Map<?, ?> parsed = JsonUtils.fromJson(raw, Map.class);
        if (parsed == null || !(parsed.get("result") instanceof List<?> list)) {
            return List.of();
        }
        List<ScoredChunk> hits = new ArrayList<>();
        for (Object element : list) {
            if (!(element instanceof Map<?, ?> item)) {
                continue;
            }
            Long chunkId = longValue(item.get("id"));
            if (chunkId == null) {
                continue;
            }
            Map<?, ?> payload = item.get("payload") instanceof Map<?, ?> value ? value : Map.of();
            hits.add(new ScoredChunk(chunkId, longValue(payload.get("paperId")),
                    intValue(payload.get("pageNumber")), stringValue(payload.get("sectionTitle")),
                    stringValue(payload.get("chunkText")), doubleValue(item.get("score"))));
        }
        return hits;
    }

    /**
     * 向量点可能残留已删除分块：按主键回查数据库，只保留存在且属于该项目的分块，
     * 文本字段以数据库为准，避免旧 payload 展示过期内容。
     */
    private List<ScoredChunk> mergeWithDatabase(Long projectId, List<ScoredChunk> hits, int limit) {
        if (hits.isEmpty()) {
            return hits;
        }
        List<Long> ids = hits.stream().map(ScoredChunk::chunkId).distinct().toList();
        Map<Long, PaperChunk> existing = new HashMap<>();
        for (PaperChunk chunk : retrievalMapper.selectChunksByIds(projectId, ids)) {
            existing.put(chunk.getId(), chunk);
        }
        List<ScoredChunk> merged = new ArrayList<>();
        for (ScoredChunk hit : hits) {
            PaperChunk chunk = existing.get(hit.chunkId());
            if (chunk == null) {
                continue;
            }
            merged.add(new ScoredChunk(chunk.getId(), chunk.getPaperId(), chunk.getPageNumber(),
                    chunk.getSectionTitle(), chunk.getChunkText(),
                    Math.max(0, Math.min(hit.score(), 1.0))));
        }
        merged.sort(Comparator.comparingDouble(ScoredChunk::score).reversed());
        return merged.size() > limit ? new ArrayList<>(merged.subList(0, limit)) : merged;
    }

    private void warnFallback(RuntimeException ex) {
        long now = System.currentTimeMillis();
        long last = lastWarnAt.get();
        if (now - last > WARN_INTERVAL_MS && lastWarnAt.compareAndSet(last, now)) {
            log.warn("Qdrant 不可用，回退本地向量检索 cause={}", ex.getMessage());
        }
    }

    private List<Float> toList(float[] vector) {
        List<Float> values = new ArrayList<>(vector.length);
        for (float value : vector) {
            values.add(value);
        }
        return values;
    }

    private Long longValue(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return Long.parseLong(text.trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private Integer intValue(Object value) {
        Long parsed = longValue(value);
        return parsed == null ? null : parsed.intValue();
    }

    private double doubleValue(Object value) {
        return value instanceof Number number ? number.doubleValue() : 0d;
    }

    private String stringValue(Object value) {
        return value == null ? null : String.valueOf(value);
    }
}
