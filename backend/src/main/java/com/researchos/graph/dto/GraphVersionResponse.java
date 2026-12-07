package com.researchos.graph.dto;

import java.time.LocalDateTime;

/**
 * 图谱版本摘要。
 */
public record GraphVersionResponse(
        Long id,
        Long projectId,
        Integer versionNo,
        String changeNote,
        Integer nodeCount,
        Integer edgeCount,
        Long createdBy,
        String creatorName,
        LocalDateTime createdAt
) {
}
