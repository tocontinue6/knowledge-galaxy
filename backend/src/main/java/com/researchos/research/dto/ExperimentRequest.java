package com.researchos.research.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;

/**
 * 实验记录新建/编辑请求。status 只允许 PLANNED / RUNNING / COMPLETED / FAILED。
 */
public record ExperimentRequest(
        @NotBlank(message = "实验名称不能为空")
        @Size(max = 255, message = "实验名称不能超过 255 字")
        String name,

        String objective,

        String method,

        @Size(max = 255, message = "模型名称不能超过 255 字")
        String modelName,

        @Size(max = 255, message = "数据集名称不能超过 255 字")
        String datasetName,

        String params,

        String metrics,

        String comparisons,

        String ablations,

        String resultSummary,

        Long paperId,

        String status,

        LocalDateTime startedAt,

        LocalDateTime finishedAt
) {
}
