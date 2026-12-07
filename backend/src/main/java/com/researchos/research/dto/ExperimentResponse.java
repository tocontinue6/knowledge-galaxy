package com.researchos.research.dto;

import java.time.LocalDateTime;

/**
 * 实验记录响应。
 */
public record ExperimentResponse(
        Long id,
        Long projectId,
        String name,
        String objective,
        String method,
        String modelName,
        String datasetName,
        String params,
        String metrics,
        String comparisons,
        String ablations,
        String resultSummary,
        Long paperId,
        String status,
        LocalDateTime startedAt,
        LocalDateTime finishedAt,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
}
