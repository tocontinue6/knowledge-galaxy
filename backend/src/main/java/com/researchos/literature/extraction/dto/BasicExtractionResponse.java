package com.researchos.literature.extraction.dto;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 关联论文基础研究信息提取响应。
 * status：NOT_STARTED（尚未提取）/ COMPLETED / PARTIAL / FAILED；解析失败时返回 FAILED 与原因。
 */
public record BasicExtractionResponse(
        Long id,
        Long projectId,
        Long paperId,
        String status,
        boolean abstractMissing,
        String errorMessage,
        String modelName,
        Integer extractionVersion,
        LocalDateTime extractedAt,
        List<Item> items) {

    public record Item(
            String fieldKey,
            String fieldLabel,
            String content,
            String evidenceText,
            Integer pageNumber,
            String sourceKind,
            String extractionStatus,
            String reason) {
    }
}
