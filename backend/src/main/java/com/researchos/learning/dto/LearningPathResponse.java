package com.researchos.learning.dto;

import java.util.List;

/**
 * 学习路径生成结果，reportId 对应自动归档的分析报告。
 */
public record LearningPathResponse(
        Long reportId,
        String goal,
        List<LearningPathStep> steps,
        String suggestion,
        String modelName
) {
}
