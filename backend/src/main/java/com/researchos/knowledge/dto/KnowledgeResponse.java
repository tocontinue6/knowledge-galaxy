package com.researchos.knowledge.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 知识条目响应。列表场景 sources 为空数组，详情才带来源。
 */
public record KnowledgeResponse(
        Long id,
        Long projectId,
        String title,
        String alias,
        String content,
        String knowledgeType,
        String researchField,
        String sourceType,
        String reviewStatus,
        BigDecimal confidence,
        List<String> tags,
        String dedupStatus,
        Long duplicateOfId,
        Long reviewedBy,
        LocalDateTime reviewedAt,
        String reviewNote,
        boolean corrected,
        Long correctedBy,
        LocalDateTime correctedAt,
        String correctionNote,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        List<KnowledgeSourceResponse> sources,
        /** 来源论文标题（列表场景取首条来源证据对应的论文），无来源时为 null */
        String sourcePaperTitle
) {
}
