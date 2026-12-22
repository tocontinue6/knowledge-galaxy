package com.researchos.integration.zotero.dto;

import java.time.LocalDateTime;

/**
 * Zotero 导入批次信息：范围、状态、阶段与成功/跳过/失败统计。
 */
public record ZoteroImportJobResponse(
        Long id,
        Long projectId,
        Long integrationId,
        Long taskId,
        String libraryType,
        String libraryId,
        String scopeType,
        String status,
        String stage,
        int totalItems,
        int processedItems,
        int successCount,
        int skippedCount,
        int failedCount,
        String errorSummary,
        LocalDateTime startedAt,
        LocalDateTime finishedAt,
        LocalDateTime createdAt
) {
}
