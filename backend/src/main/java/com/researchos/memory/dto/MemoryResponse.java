package com.researchos.memory.dto;

import java.time.LocalDateTime;

/**
 * 个人记忆响应，字段与建设方案 §3.5 契约一致。
 */
public record MemoryResponse(
        Long id,
        String memoryType,
        String scope,
        Long projectId,
        String taskType,
        String content,
        String status,
        String sourceType,
        Long sourceId,
        Integer priority,
        Integer useCount,
        LocalDateTime lastUsedAt,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
}
