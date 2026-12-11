package com.researchos.observability.dto;

/**
 * 按天调用统计。
 */
public record ModelCallDailyStat(
        String date,
        long calls,
        long successCalls,
        double successRate,
        int avgLatencyMs
) {
}
