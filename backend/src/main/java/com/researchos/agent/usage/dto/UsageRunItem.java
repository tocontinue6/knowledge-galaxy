package com.researchos.agent.usage.dto;

import java.time.LocalDateTime;

/**
 * 账单明细：每次运行一行，费用单位微分，倍率为万分比快照。
 */
public record UsageRunItem(
        Long id,
        Long runId,
        Long taskId,
        Long projectId,
        String projectName,
        String modelName,
        String billSource,
        int multiplierBp,
        boolean fallback,
        String action,
        int promptTokens,
        int completionTokens,
        int totalTokens,
        long costMicros,
        LocalDateTime createdAt
) {
}
