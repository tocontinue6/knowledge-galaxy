package com.researchos.translation.dto;

import java.time.LocalDateTime;

/**
 * 全文翻译视图：同文献 + 目标语言只保留一份生效译文。
 */
public record TranslationResponse(
        Long id,
        Long paperId,
        String sourceLang,
        String targetLang,
        Long modelProfileId,
        String status,
        Integer segmentCount,
        Integer translatedCount,
        String errorMessage,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
}
