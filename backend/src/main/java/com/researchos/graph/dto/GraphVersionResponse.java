package com.researchos.graph.dto;

import java.time.LocalDateTime;

/**
 * 图谱版本摘要。publish_status=PUBLISHED 表示该快照为项目当前正式发布的图谱。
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
        LocalDateTime createdAt,
        String publishStatus,
        LocalDateTime publishedAt,
        Long publishedBy,
        String publisherName
) {
}
