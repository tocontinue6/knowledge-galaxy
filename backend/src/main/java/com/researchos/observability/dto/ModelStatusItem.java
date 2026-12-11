package com.researchos.observability.dto;

/**
 * 用户侧模型状态：最近 N 小时的成功率与平均延迟；样本不足时由前端标注。
 */
public record ModelStatusItem(
        String modelName,
        Long modelProfileId,
        long calls,
        long successCalls,
        double successRate,
        int avgLatencyMs,
        boolean sampleSufficient
) {
}
