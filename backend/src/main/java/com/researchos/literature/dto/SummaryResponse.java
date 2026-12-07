package com.researchos.literature.dto;

import java.time.LocalDateTime;

/**
 * 结构化摘要响应。content 为解析后的 JSON（字段见 Prompt 约定）。
 * status: COMPLETED / PARTIAL（模型输出不合法时的降级结果）。
 */
public record SummaryResponse(
        Long id,
        Long paperId,
        String summaryType,
        Object content,
        String modelName,
        Integer version,
        String status,
        LocalDateTime createdAt
) {
}
