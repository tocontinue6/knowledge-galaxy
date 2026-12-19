package com.researchos.memory.dto;

import java.time.LocalDateTime;

/**
 * 记忆变更历史响应（只追加记录）。
 */
public record MemoryFeedbackResponse(
        Long id,
        Long memoryId,
        Long candidateId,
        String action,
        String beforeContent,
        String afterContent,
        String note,
        LocalDateTime createdAt
) {
}
