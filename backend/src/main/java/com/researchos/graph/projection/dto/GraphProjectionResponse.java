package com.researchos.graph.projection.dto;

import java.time.LocalDateTime;

/**
 * 项目图谱投影状态响应。
 */
public record GraphProjectionResponse(
        Long projectId,
        String projectName,
        String status,
        Long backfillTaskId,
        Long checkpointEventId,
        Integer totalNodes,
        Integer processedNodes,
        Integer totalRelations,
        Integer processedRelations,
        Integer pendingEvents,
        Integer failedEvents,
        LocalDateTime lastSyncedAt,
        LocalDateTime lastReconciledAt,
        Integer lastReconcileDiff,
        LocalDateTime readyAt,
        String degradedReason,
        String errorMessage,
        LocalDateTime updatedAt
) {
}
