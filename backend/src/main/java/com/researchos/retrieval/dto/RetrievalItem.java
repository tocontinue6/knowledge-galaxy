package com.researchos.retrieval.dto;

/**
 * 检索命中项。chunk 与知识条目共用同一结构：
 * chunk 带 paperId/chunkId/pageNumber，知识条目带 knowledgeId，前端按 type 区分渲染。
 */
public record RetrievalItem(String type, Long paperId, Long chunkId, Long knowledgeId,
                            Integer pageNumber, String sectionTitle, String knowledgeType,
                            String title, String text, double vectorScore, double keywordScore,
                            double score) {
}
