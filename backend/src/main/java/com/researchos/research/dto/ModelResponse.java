package com.researchos.research.dto;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 模型与算法响应，paperIds 由 JSON 列还原为数组。
 */
public record ModelResponse(
        Long id,
        Long projectId,
        String name,
        String category,
        String principle,
        String architecture,
        String pros,
        String cons,
        String applicableTasks,
        String versions,
        String experimentResults,
        List<Long> paperIds,
        String codeUrl,
        String visibility,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
}
