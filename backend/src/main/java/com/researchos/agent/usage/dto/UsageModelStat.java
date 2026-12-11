package com.researchos.agent.usage.dto;

/**
 * 按模型维度的用量统计：tokens 与费用均已是聚合值。
 */
public record UsageModelStat(
        String modelName,
        String billSource,
        long runs,
        long promptTokens,
        long completionTokens,
        long totalTokens,
        long costMicros
) {
}
