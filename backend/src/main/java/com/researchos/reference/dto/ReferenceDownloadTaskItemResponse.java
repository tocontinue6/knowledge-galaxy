package com.researchos.reference.dto;

import java.time.LocalDateTime;

/**
 * 批量下载任务明细响应。status 与引用文献下载状态枚举保持一致。
 */
public record ReferenceDownloadTaskItemResponse(
        Long id,
        Long taskId,
        Long referencePaperId,
        Integer referenceIndex,
        String title,
        String status,
        int retryCount,
        String sourceUrl,
        String failureReason,
        LocalDateTime startedAt,
        LocalDateTime completedAt) {
}
