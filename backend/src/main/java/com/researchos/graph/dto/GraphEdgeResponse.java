package com.researchos.graph.dto;

import java.math.BigDecimal;

/**
 * 图谱边：只包含两端节点都可见的关系。
 */
public record GraphEdgeResponse(
        Long id,
        Long sourceId,
        Long targetId,
        String relationType,
        String label,
        String sourceType,
        String reviewStatus,
        BigDecimal confidence,
        String description,
        Long paperId,
        String evidenceText,
        Integer evidencePage,
        Long evidenceChunkId,
        String judgmentType,
        boolean published
) {
}
