package com.researchos.research.dto;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 科研成果响应。
 */
public record AchievementResponse(
        Long id,
        Long projectId,
        String title,
        String achievementType,
        String status,
        LocalDate achievedAt,
        String venue,
        String authorOrder,
        String proofUrl,
        String description,
        Integer publicVisible,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
}
