package com.researchos.memory.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 候选记忆响应：包含触发原文与来源，便于用户确认前判断。
 */
public record MemoryCandidateResponse(
        Long id,
        Long projectId,
        String memoryType,
        String scope,
        String taskType,
        String content,
        String evidenceText,
        String sourceType,
        Long sourceId,
        String sourceRef,
        BigDecimal confidence,
        String status,
        LocalDateTime expiresAt,
        LocalDateTime createdAt
) {
}
