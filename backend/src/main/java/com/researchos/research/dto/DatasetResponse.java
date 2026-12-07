package com.researchos.research.dto;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 数据集响应，paperIds 由 JSON 列还原为数组。
 */
public record DatasetResponse(
        Long id,
        Long projectId,
        String name,
        String source,
        String description,
        String domain,
        String scale,
        String dataType,
        String taskType,
        String metrics,
        String downloadUrl,
        String usageTerms,
        List<Long> paperIds,
        String visibility,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
}
