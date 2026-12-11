package com.researchos.agent.usage.dto;

/**
 * 按项目维度的用量统计；未绑定项目的运行 projectId 为空。
 */
public record UsageProjectStat(
        Long projectId,
        String projectName,
        long runs,
        long totalTokens,
        long costMicros
) {
}
