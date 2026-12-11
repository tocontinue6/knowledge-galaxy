package com.researchos.task.dto;

import java.time.LocalDateTime;

/**
 * 任务响应。
 */
public record TaskResponse(
        Long id,
        Long projectId,
        String taskType,
        Long businessId,
        String status,
        String currentStage,
        Integer progress,
        Integer retryCount,
        Integer maxRetry,
        String errorMessage,
        LocalDateTime startedAt,
        LocalDateTime finishedAt,
        LocalDateTime createdAt
) {
}
