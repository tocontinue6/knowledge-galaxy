package com.researchos.graph.dto;

import java.time.LocalDateTime;

/**
 * 图谱版本详情，snapshot 为解析后的节点与关系对象。
 */
public record GraphVersionDetailResponse(
        Long id,
        Integer versionNo,
        String changeNote,
        String creatorName,
        LocalDateTime createdAt,
        String publishStatus,
        LocalDateTime publishedAt,
        Long publishedBy,
        String publisherName,
        Object snapshot
) {
}
