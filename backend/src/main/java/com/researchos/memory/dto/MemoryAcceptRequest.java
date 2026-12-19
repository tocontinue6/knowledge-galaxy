package com.researchos.memory.dto;

/**
 * 确认候选记忆请求：字段为 null 表示沿用候选内容；允许确认前修改内容与作用范围。
 */
public record MemoryAcceptRequest(
        String memoryType,
        String scope,
        Long projectId,
        String taskType,
        String content,
        Integer priority
) {
}
