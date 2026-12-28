package com.researchos.retrieval.embedding;

import com.researchos.literature.PaperChunk;
import com.researchos.model.EmbeddingClient;
import com.researchos.retrieval.mapper.RetrievalMapper;
import com.researchos.retrieval.vector.VectorCodec;
import com.researchos.retrieval.vector.VectorStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * 分块向量生成。解析完成后由 EMBEDDING 任务调用，也支持手工重建。
 * 单批最多 25 条（百炼限制），失败向上抛出由任务标记 FAILED，检索侧仍可降级为关键词。
 * 向量先落库（主存储），再同步到外部向量索引（配置 qdrant 时生效，失败自动降级）。
 */
@Service
public class EmbeddingService {

    private static final Logger log = LoggerFactory.getLogger(EmbeddingService.class);
    private static final int BATCH_SIZE = 25;
    private static final int MAX_INPUT_CHARS = 3000;

    private final EmbeddingClientResolver clientResolver;
    private final RetrievalMapper retrievalMapper;
    private final VectorStore vectorStore;

    public EmbeddingService(EmbeddingClientResolver clientResolver, RetrievalMapper retrievalMapper,
                            VectorStore vectorStore) {
        this.clientResolver = clientResolver;
        this.retrievalMapper = retrievalMapper;
        this.vectorStore = vectorStore;
    }

    /**
     * @param businessId 大于 0 表示只重建该文献，否则重建项目内全部文献
     */
    public int embed(Long userId, Long projectId, Long businessId) {
        if (projectId == null) {
            return 0;
        }
        EmbeddingClient embeddingClient = clientResolver.resolve(userId);
        if (embeddingClient == null) {
            log.info("用户 {} 未配置向量模型且不可使用平台向量 Key，跳过向量生成 projectId={}",
                    userId, projectId);
            return 0;
        }
        if (businessId != null && businessId > 0) {
            return embedPaper(embeddingClient, projectId, businessId);
        }
        int total = 0;
        for (Long paperId : retrievalMapper.selectPaperIds(projectId)) {
            total += embedPaper(embeddingClient, projectId, paperId);
        }
        return total;
    }

    private int embedPaper(EmbeddingClient embeddingClient, Long projectId, Long paperId) {
        List<PaperChunk> chunks = retrievalMapper.selectChunksForEmbedding(projectId, paperId);
        int updated = 0;
        for (int start = 0; start < chunks.size(); start += BATCH_SIZE) {
            List<PaperChunk> batch = chunks.subList(start, Math.min(start + BATCH_SIZE, chunks.size()));
            List<String> texts = new ArrayList<>(batch.size());
            List<PaperChunk> targets = new ArrayList<>(batch.size());
            for (PaperChunk chunk : batch) {
                String text = truncate(chunk.getChunkText());
                if (text.isEmpty()) {
                    continue;
                }
                texts.add(text);
                targets.add(chunk);
            }
            if (texts.isEmpty()) {
                continue;
            }
            List<float[]> vectors = embeddingClient.embedBatch(texts);
            for (int i = 0; i < targets.size(); i++) {
                float[] vector = vectors.get(i);
                if (vector == null) {
                    continue;
                }
                retrievalMapper.updateEmbedding(targets.get(i).getId(), VectorCodec.toBytes(vector),
                        embeddingClient.modelName());
                vectorStore.upsert(projectId, targets.get(i), vector);
                updated++;
            }
        }
        log.info("向量生成完成 projectId={} paperId={} chunks={} model={}", projectId, paperId,
                updated, embeddingClient.modelName());
        return updated;
    }

    private String truncate(String text) {
        if (text == null) {
            return "";
        }
        String trimmed = text.trim();
        return trimmed.length() > MAX_INPUT_CHARS ? trimmed.substring(0, MAX_INPUT_CHARS) : trimmed;
    }
}
