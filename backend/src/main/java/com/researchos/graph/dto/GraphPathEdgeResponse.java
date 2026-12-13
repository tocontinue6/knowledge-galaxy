package com.researchos.graph.dto;

import java.math.BigDecimal;

/**
 * 关系路径上的一条边：保留关系方向、判断方式与主证据，
 * 完整证据列表仍通过关系详情接口查询。
 */
public record GraphPathEdgeResponse(
        Long relationId,
        Long sourceId,
        Long targetId,
        String sourceTitle,
        String targetTitle,
        String relationType,
        String label,
        String description,
        String sourceType,
        String reviewStatus,
        String judgmentType,
        BigDecimal confidence,
        Long paperId,
        String paperTitle,
        String evidenceText,
        Integer evidencePage,
        Long evidenceChunkId
) {
}
