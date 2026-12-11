package com.researchos.observability.dto;

/**
 * 按模型维度的调用统计。
 */
public record ModelCallStat(
        String modelName,
        String provider,
        long calls,
        long successCalls,
        double successRate,
        int avgLatencyMs,
        long promptTokens,
        long completionTokens
) {
}
