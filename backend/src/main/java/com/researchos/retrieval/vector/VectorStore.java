package com.researchos.retrieval.vector;

import com.researchos.literature.PaperChunk;

import java.util.List;

/**
 * 向量检索边界。默认使用数据库内 BLOB + 应用层扫描（local），
 * 配置 app.vector.provider=qdrant 可切换到 Qdrant；两者对上层接口一致。
 */
public interface VectorStore {

    List<ScoredChunk> search(Long projectId, float[] queryVector, int limit);

    /**
     * 项目内是否已有可用向量。没有时检索降级为关键词，不触发 Embedding 调用。
     */
    boolean hasVectors(Long projectId);

    /**
     * 向量生成后同步索引。本地实现以数据库 BLOB 为准，无需额外动作。
     */
    default void upsert(Long projectId, PaperChunk chunk, float[] vector) {
        // 本地实现无需外部索引
    }

    /**
     * 计算余弦相似度，供知识侧临时向量比较复用；维度不一致或零向量返回 0。
     */
    double cosine(float[] left, float[] right);

    record ScoredChunk(Long chunkId, Long paperId, Integer pageNumber, String sectionTitle,
                       String chunkText, double score) {
    }
}
