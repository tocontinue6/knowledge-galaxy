package com.researchos.researchrelation.dto;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 核心论文与某篇关联论文的最新研究关系分析响应。
 * status：NOT_ANALYZED（尚未分析）/ RELATION_FOUND / NO_RELATION / UNCERTAIN / FAILED。
 */
public record ResearchRelationAnalysisResponse(
        Long id,
        Long projectId,
        Long corePaperId,
        Long relatedPaperId,
        String corePaperTitle,
        String relatedPaperTitle,
        Integer relationVersion,
        String status,
        String summary,
        String errorMessage,
        boolean stale,
        String staleReason,
        LocalDateTime staleAt,
        Long coreMainlineId,
        Integer coreMainlineVersion,
        Long coreBasicExtractionId,
        Long relatedBasicExtractionId,
        String modelName,
        LocalDateTime analyzedAt,
        List<ResearchRelationItemResponse> relations) {
}
