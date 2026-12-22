package com.researchos.reference.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * 结构化引用文献响应。缺失字段返回 null 或空列表，不填充猜测值。
 */
public record ReferencePaperResponse(
        Long id,
        Long projectId,
        Long corePaperId,
        int referenceIndex,
        String teiId,
        String title,
        List<String> authors,
        Integer year,
        String doi,
        String journal,
        String oaStatus,
        String oaUrl,
        String landingPageUrl,
        String openalexId,
        String semanticScholarId,
        String abstractText,
        String referenceText,
        List<String> citationContexts,
        String matchStatus,
        String matchSource,
        String matchConfidence,
        String importanceLevel,
        BigDecimal importanceScore,
        String citationType,
        String recommendationReason,
        String recommendationConfidence,
        String downloadStatus,
        Long fileId,
        String filePath,
        String fileSource,
        String versionType,
        String failureReason) {
}
