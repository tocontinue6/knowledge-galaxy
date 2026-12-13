package com.researchos.graph.dto;

/**
 * 跨论文探索中的一条匹配记录：明确指向某个知识实体、
 * 关系与原文证据，不包含语义相似度推断。
 */
public record CrossPaperMatchResponse(
        Long paperId,
        Long knowledgeId,
        String knowledgeTitle,
        String knowledgeType,
        Long relationId,
        String relationType,
        String relationDirection,
        String judgmentType,
        String reviewStatus,
        String evidenceText,
        Integer evidencePage,
        Long evidenceChunkId
) {
}
