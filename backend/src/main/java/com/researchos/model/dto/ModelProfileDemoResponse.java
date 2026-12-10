package com.researchos.model.dto;

/**
 * 调用演示结果：模型名、耗时与回答；token 为按字符估算值，仅用于演示展示。
 */
public record ModelProfileDemoResponse(
        Long profileId,
        String provider,
        String modelName,
        long latencyMs,
        String answer,
        int promptTokens,
        int completionTokens
) {
}
