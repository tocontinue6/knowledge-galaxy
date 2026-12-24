package com.researchos.researchrelation.dto;

/**
 * 研究关系联合阅读中展示的单条已保存关系（含双方对应对象、关系说明、双方证据与页码、置信度、确认状态）。
 */
public record ResearchRelationJointRelation(
        Long id,
        Long relatedPaperId,
        Long coreMainlineNodeId,
        String mainlineNodeTitle,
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
        String confirmStatus) {
}
