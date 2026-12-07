package com.researchos.agent.dto;

import java.time.LocalDateTime;

/**
 * 工具调用明细（只含名称、状态与耗时，不含思维链）。
 */
public record ToolCallResponse(Long id, String toolName, String status, Integer durationMs,
                               LocalDateTime createdAt) {
}
