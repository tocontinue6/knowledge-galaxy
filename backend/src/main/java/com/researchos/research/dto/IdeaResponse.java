package com.researchos.research.dto;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 科研想法响应，tags 与 linkedKnowledgeIds 由 JSON 列还原为数组。
 */
public record IdeaResponse(
        Long id,
        Long projectId,
        String title,
        String content,
        String status,
        String priority,
        Integer progress,
        List<String> tags,
        List<Long> linkedKnowledgeIds,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
}
