package com.researchos.memory.dto;

/**
 * 编辑个人记忆请求：字段为 null 表示保持原值。
 */
public record MemoryUpdateRequest(
        String memoryType,
        String scope,
        Long projectId,
        String taskType,
        String content,
        Integer priority
) {
}
