package com.researchos.agent.usage.dto;

import java.time.LocalDate;
import java.util.List;

/**
 * 用量汇总：按当前用户与时间范围聚合，并给出按模型、按项目的分布。
 */
public record UsageSummaryResponse(
        LocalDate from,
        LocalDate to,
        long totalRuns,
        long totalPromptTokens,
        long totalCompletionTokens,
        long totalTokens,
        long totalCostMicros,
        long platformCostMicros,
        long byokCostMicros,
        long platformRuns,
        long byokRuns,
        List<UsageModelStat> byModel,
        List<UsageProjectStat> byProject
) {
}
