package com.researchos.annotation.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 批注响应：rects 已从 JSON 还原为结构化矩形，tags/extra 还原为数组与对象，前端可直接渲染。
 * 新增字段全部带默认值，兼容既有前端读取。
 */
public record AnnotationResponse(
        Long id,
        Long paperId,
        Integer pageNumber,
        String quote,
        String comment,
        String color,
        String annotationType,
        String source,
        String syncStatus,
        List<String> tags,
        Map<String, Object> extra,
        List<NormalizedRect> rects,
        BigDecimal pageWidth,
        BigDecimal pageHeight,
        String prefixText,
        String suffixText,
        Integer textOffsetStart,
        Integer textOffsetEnd,
        String pdfFileHash,
        String annotationSortIndex,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
}
