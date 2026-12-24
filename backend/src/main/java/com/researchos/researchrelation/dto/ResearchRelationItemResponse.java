package com.researchos.researchrelation.dto;

import java.time.LocalDateTime;

/**
 * 单条研究关系响应：包含双方对应对象、说明、双方证据与页码、置信度、证据状态、确认状态。
 */
public record ResearchRelationItemResponse(
        Long id,
        Long coreMainlineNodeId,
        String relationType,
        String relationLabel,
        String coreObject,
        String relatedObject,
        String explanation,
        String coreEvidence,
        Integer corePage,
        String relatedEvidence,
        Integer relatedPage,
        String confidence,
        String evidenceStatus,
        String confirmStatus,
        Long confirmedBy,
        LocalDateTime confirmedAt) {
}
