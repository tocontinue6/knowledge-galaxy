package com.researchos.retrieval.vector;

import com.researchos.literature.PaperChunk;
import com.researchos.retrieval.mapper.RetrievalMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 本地向量存储：向量以 float32 BLOB 存在 biz_paper_chunk，查询时在应用层做余弦相似度。
 * 通过 max-scan-chunks 限制单次扫描行数，避免数据量增长后扫描失控；超限记录告警。
 */
@Component
@ConditionalOnProperty(name = "app.vector.provider", havingValue = "local", matchIfMissing = true)
public class LocalVectorStore implements VectorStore {

    private static final Logger log = LoggerFactory.getLogger(LocalVectorStore.class);

    private final RetrievalMapper retrievalMapper;
    private final int maxScanChunks;

    public LocalVectorStore(RetrievalMapper retrievalMapper, VectorProperties properties) {
        this.retrievalMapper = retrievalMapper;
        this.maxScanChunks = Math.max(properties.getMaxScanChunks(), 1000);
    }

    @Override
    public List<ScoredChunk> search(Long projectId, float[] queryVector, int limit) {
        if (queryVector == null || limit <= 0) {
            return List.of();
        }
        double queryNorm = norm(queryVector);
        if (queryNorm == 0) {
            return List.of();
        }
        List<PaperChunk> chunks = retrievalMapper.selectVectors(projectId, maxScanChunks + 1);
        if (chunks.size() > maxScanChunks) {
            log.warn("本地向量扫描已达上限 projectId={} limit={}，建议切换 app.vector.provider=qdrant",
                    projectId, maxScanChunks);
            chunks = chunks.subList(0, maxScanChunks);
        }
        List<ScoredChunk> hits = new ArrayList<>();
        for (PaperChunk chunk : chunks) {
            float[] vector = VectorCodec.fromBytes(chunk.getEmbedding());
            // 维度被改动过的历史向量直接跳过，避免相似度无意义
            if (vector == null || vector.length != queryVector.length) {
                continue;
            }
            double norm = norm(vector);
            if (norm == 0) {
                continue;
            }
            double cosine = dot(queryVector, vector) / (queryNorm * norm);
            if (cosine <= 0) {
                continue;
            }
            hits.add(new ScoredChunk(chunk.getId(), chunk.getPaperId(), chunk.getPageNumber(),
                    chunk.getSectionTitle(), chunk.getChunkText(), Math.min(cosine, 1.0)));
        }
        hits.sort(Comparator.comparingDouble(ScoredChunk::score).reversed());
        return hits.size() > limit ? new ArrayList<>(hits.subList(0, limit)) : hits;
    }

    @Override
    public boolean hasVectors(Long projectId) {
        return retrievalMapper.countVectors(projectId) > 0;
    }

    @Override
    public double cosine(float[] left, float[] right) {
        if (left == null || right == null || left.length != right.length) {
            return 0;
        }
        double leftNorm = norm(left);
        double rightNorm = norm(right);
        if (leftNorm == 0 || rightNorm == 0) {
            return 0;
        }
        return Math.max(0, Math.min(dot(left, right) / (leftNorm * rightNorm), 1.0));
    }

    private double norm(float[] vector) {
        double sum = 0;
        for (float value : vector) {
            sum += value * value;
        }
        return Math.sqrt(sum);
    }

    private double dot(float[] left, float[] right) {
        double sum = 0;
        for (int i = 0; i < left.length; i++) {
            sum += left[i] * right[i];
        }
        return sum;
    }
}
