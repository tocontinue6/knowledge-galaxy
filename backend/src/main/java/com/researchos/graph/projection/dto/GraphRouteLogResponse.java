package com.researchos.graph.projection.dto;

import java.time.LocalDateTime;

/**
 * 图查询路由与回退日志响应。
 */
public record GraphRouteLogResponse(
        Long id,
        Long projectId,
        String queryType,
        String requestedMode,
        String actualEngine,
        boolean fallback,
        String fallbackReason,
        Integer durationMs,
        Integer resultNodes,
        Integer resultEdges,
        Integer shadowDiffCount,
        LocalDateTime createdAt
) {
}
