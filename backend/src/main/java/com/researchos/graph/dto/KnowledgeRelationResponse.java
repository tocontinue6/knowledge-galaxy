package com.researchos.graph.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 知识关系响应：附带两端标题，前端审核面板无需二次查询。
 */
public record KnowledgeRelationResponse(
        Long id,
        Long projectId,
        Long sourceKnowledgeId,
        Long targetKnowledgeId,
        String sourceTitle,
        String targetTitle,
        String relationType,
        String label,
        String description,
        String sourceType,
        String reviewStatus,
        BigDecimal confidence,
        Long paperId,
        String evidenceText,
        Integer evidencePage,
        Long evidenceChunkId,
        String judgmentType,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
}
