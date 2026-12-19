package com.researchos.memory.dto;

/**
 * 手动新增个人记忆请求。
 */
public record MemoryCreateRequest(
        String memoryType,
        String scope,
        Long projectId,
        String taskType,
        String content,
        Integer priority
) {
}
