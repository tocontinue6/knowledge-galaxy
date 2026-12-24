package com.researchos.retrieval.keyword;

import com.researchos.retrieval.ChunkHit;
import com.researchos.retrieval.mapper.RetrievalMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 关键词召回：优先 MySQL FULLTEXT(ngram)，语句不可用或零命中时回退 LIKE。
 * 归一化后的 score 落在 [0,1]，与向量分一起参与重排。
 */
@Component
public class KeywordStore {

    private static final Logger log = LoggerFactory.getLogger(KeywordStore.class);
    private static final double LIKE_SCORE = 0.9;

    private final RetrievalMapper retrievalMapper;

    public KeywordStore(RetrievalMapper retrievalMapper) {
        this.retrievalMapper = retrievalMapper;
    }

    public List<ChunkHit> search(Long projectId, String query, int limit) {
        String keyword = query == null ? "" : query.trim();
        if (keyword.isEmpty() || limit <= 0) {
            return List.of();
        }
        try {
            List<ChunkHit> hits = retrievalMapper.fulltextSearch(projectId, keyword, limit);
            if (!hits.isEmpty()) {
                normalize(hits);
                return hits;
            }
        } catch (RuntimeException ex) {
            // 索引缺失、分词器配置差异等都会走到这里，降级不阻断检索
            log.warn("FULLTEXT 检索不可用，回退 LIKE：{}", ex.getMessage());
        }
        List<ChunkHit> hits = retrievalMapper.likeSearch(projectId, keyword, limit);
        for (ChunkHit hit : hits) {
            hit.setScore(LIKE_SCORE);
        }
        return hits;
    }

    /** 单篇文献关键词召回：调用方已校验论文访问权限，仅按 paper_id 检索 */
    public List<ChunkHit> searchByPaper(Long paperId, String query, int limit) {
        String keyword = query == null ? "" : query.trim();
        if (keyword.isEmpty() || limit <= 0) {
            return List.of();
        }
        List<ChunkHit> hits = retrievalMapper.fulltextSearchByPaper(paperId, keyword, limit);
        if (!hits.isEmpty()) {
            normalize(hits);
        }
        return hits;
    }

    /** 单篇文献顺序分块：关键词无命中时作为兜底，保证选区提问有可引用原文 */
    public List<ChunkHit> chunksByPaper(Long paperId, int limit) {
        if (limit <= 0) {
            return List.of();
        }
        return retrievalMapper.selectChunksByPaper(paperId, limit);
    }

    /**
     * 全局对话关键词召回：在用户可访问的全部文献分块内检索，
     * 先全文索引，再按词元 LIKE 兜底；无可用词元时返回空。
     */
    public List<ChunkHit> searchForUser(Long userId, String query, List<String> tokens, int limit) {
        String keyword = query == null ? "" : query.trim();
        if (keyword.isEmpty() || limit <= 0) {
            return List.of();
        }
        try {
            List<ChunkHit> hits = retrievalMapper.fulltextSearchForUser(userId, keyword, limit);
            if (!hits.isEmpty()) {
                normalize(hits);
                return hits;
            }
        } catch (RuntimeException ex) {
            log.warn("全局 FULLTEXT 检索不可用，回退词元 LIKE：{}", ex.getMessage());
        }
        if (tokens == null || tokens.isEmpty()) {
            return List.of();
        }
        List<ChunkHit> hits = retrievalMapper.likeSearchForUser(userId, tokens, limit);
        for (ChunkHit hit : hits) {
            hit.setScore(LIKE_SCORE);
        }
        return hits;
    }

    private void normalize(List<ChunkHit> hits) {
        double max = hits.stream()
                .mapToDouble(hit -> hit.getScore() == null ? 0 : hit.getScore())
                .max().orElse(0);
        for (ChunkHit hit : hits) {
            double raw = hit.getScore() == null ? 0 : hit.getScore();
            hit.setScore(max > 0 ? raw / max : 0);
        }
    }
}
