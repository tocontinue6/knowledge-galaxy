package com.researchos.researchrelation.dto;

/**
 * 多篇分析报告复用的已保存研究关系：仅包含未过期、双方证据充分且未被驳回的关系。
 */
public record ReportResearchRelation(
        Long corePaperId,
        String corePaperTitle,
        Long relatedPaperId,
        String relatedPaperTitle,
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
        String confirmStatus) {
}
