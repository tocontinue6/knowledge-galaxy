package com.researchos.literature.dto;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 版本档案响应。
 */
public record PaperVersionResponse(
        Long id,
        String versionLabel,
        String venue,
        LocalDate publishedAt,
        String note,
        LocalDateTime createdAt
) {
}
