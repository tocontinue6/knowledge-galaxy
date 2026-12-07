package com.researchos.annotation.dto;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 批注响应：rects 已从 JSON 还原为结构化矩形，前端可直接渲染。
 */
public record AnnotationResponse(
        Long id,
        Long paperId,
        Integer pageNumber,
        String quote,
        String comment,
        String color,
        List<NormalizedRect> rects,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
}
