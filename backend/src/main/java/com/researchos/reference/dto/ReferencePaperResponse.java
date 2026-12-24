package com.researchos.reference.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 结构化引用文献 / 关联候选响应。缺失字段返回 null 或空列表，不填充猜测值。
 * 第 1 步新增：来源方向、程序初筛年份优先级、AI 精筛两类相关性、确认纳入状态。
 */
public record ReferencePaperResponse(
        Long id,
        Long projectId,
        Long corePaperId,
        String sourceType,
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
        BigDecimal contentRelevance,
        BigDecimal methodRelevance,
        String relevanceType,
        String yearPriority,
        String citationType,
        String recommendationReason,
        String recommendationConfidence,
        String screeningReason,
        String screeningConfidence,
        String downloadStatus,
        Long fileId,
        String filePath,
        String fileSource,
        String versionType,
        String failureReason,
        String includedStatus,
        Long includedPaperId,
        LocalDateTime includedAt,
        String basicExtractionStatus,
        String basicExtractionError,
        Long basicExtractionId,
        String connectionType,
        BigDecimal associationScore,
        String recommendationLevel,
        Long matchedKnowledgeNodeId,
        String matchedKnowledgeNodeTitle,
        String matchedKnowledgeNodeType,
        String associationReason,
        String coreEvidence,
        String candidateEvidence,
        String evidenceCompleteness,
        String verificationStatus,
        LocalDateTime associationUpdatedAt) {
}
