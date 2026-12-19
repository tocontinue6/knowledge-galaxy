package com.researchos.graph.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 知识关系响应：附带两端标题与关系类型解析结果，前端审核面板/详情页无需二次查询。
 *
 * <p>relationTypeLabel 为受控关系标签（旧记录按兼容标签解析），relationKind 区分
 * SEMANTIC（重要语义关联）、HIERARCHY（层级归属）与 LEGACY（旧图谱兼容记录）。</p>
 */
public record KnowledgeRelationResponse(
        Long id,
        Long projectId,
        Long sourceKnowledgeId,
        Long targetKnowledgeId,
        String sourceTitle,
        String targetTitle,
        String relationType,
        String relationTypeLabel,
        String relationKind,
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
