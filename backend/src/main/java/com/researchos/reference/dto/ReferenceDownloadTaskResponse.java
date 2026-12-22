package com.researchos.reference.dto;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 引用论文后台批量下载任务响应（前端轮询使用）。
 * progress 由 successCount + failedCount 占总条目比例计算。
 */
public record ReferenceDownloadTaskResponse(
        Long id,
        Long projectId,
        Long corePaperId,
        int totalCount,
        int successCount,
        int failedCount,
        int pendingCount,
        int progress,
        String taskStatus,
        String errorMessage,
        LocalDateTime createdAt,
        LocalDateTime startedAt,
        LocalDateTime completedAt,
        List<ReferenceDownloadTaskItemResponse> items) {
}
