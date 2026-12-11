package com.researchos.observability.dto;

import java.time.LocalDate;
import java.util.List;

/**
 * 管理端模型调用看板：成功率、P95/平均延迟、按模型调用量、错误 Top5 与按天趋势。
 */
public record ModelCallOverviewResponse(
        LocalDate from,
        LocalDate to,
        long totalCalls,
        long successCalls,
        double successRate,
        int p95LatencyMs,
        int avgLatencyMs,
        List<ModelCallStat> byModel,
        List<ModelCallErrorStat> topErrors,
        List<ModelCallDailyStat> daily
) {
}
