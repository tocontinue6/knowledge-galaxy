package com.researchos.graph.projection.dto;

import java.time.LocalDateTime;

/**
 * 投影 Outbox 事件响应（管理端失败/死信列表与重放）。
 */
public record GraphOutboxEventResponse(
        Long id,
        String eventId,
        Long projectId,
        String aggregateType,
        String aggregateId,
        Long aggregateVersion,
        String eventType,
        String batchId,
        Integer batchSequence,
        Integer batchSize,
        Object payload,
        String status,
        Integer retryCount,
        Integer maxRetry,
        LocalDateTime nextRetryAt,
        String errorMessage,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        LocalDateTime processedAt
) {
}
