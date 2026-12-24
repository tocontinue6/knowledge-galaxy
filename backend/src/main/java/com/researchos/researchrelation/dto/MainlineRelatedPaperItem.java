package com.researchos.researchrelation.dto;

import java.util.List;

/**
 * 方法节点下一组关联论文：包含关系类型、简要说明、确认状态与有效研究关系明细（含双方证据与页码）。
 */
public record MainlineRelatedPaperItem(
        Long relatedPaperId,
        String relatedPaperTitle,
        Integer relatedPaperYear,
        String primaryRelationType,
        String primaryRelationLabel,
        String relationSummary,
        String maxConfidence,
        boolean hasPendingConfirm,
        int relationCount,
        List<ResearchRelationItemResponse> relations) {
}
