package com.researchos.literature.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 引用关系响应。语义分析字段为空表示尚未分析。
 */
public record PaperReferenceResponse(
        Long id,
        String citedTitle,
        String citedDoi,
        Integer citedYear,
        String rawText,
        String citationIntent,
        String relationType,
        String analysisText,
        Integer evidencePage,
        String evidenceText,
        BigDecimal confidence,
        String analysisStatus,
        LocalDateTime analyzedAt,
        boolean corrected,
        Long correctedBy,
        LocalDateTime correctedAt,
        String correctionNote,
        LocalDateTime createdAt
) {
}
