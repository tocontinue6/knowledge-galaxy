package com.researchos.insight.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 科研空白响应。
 */
public record ResearchGapResponse(
        Long id,
        Long projectId,
        String title,
        String description,
        String gapType,
        String origin,
        String rationale,
        String feasibility,
        String potentialValue,
        BigDecimal confidence,
        String evidenceNote,
        String status,
        List<GapEvidence> evidence,
        String modelName,
        boolean corrected,
        Long correctedBy,
        LocalDateTime correctedAt,
        String correctionNote,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
}
