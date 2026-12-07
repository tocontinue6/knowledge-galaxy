package com.researchos.moderation.dto;

import java.time.LocalDateTime;

/**
 * 举报响应，包含举报人与处理人名称，便于后台展示。
 */
public record ReportResponse(
        Long id,
        Long reporterId,
        String reporterName,
        String resourceType,
        Long resourceId,
        String resourceTitle,
        Long projectId,
        String reason,
        String description,
        String status,
        Long handlerId,
        String handlerName,
        LocalDateTime handledAt,
        String handleNote,
        LocalDateTime createdAt
) {
}
