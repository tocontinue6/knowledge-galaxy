package com.researchos.agent.usage.dto;

/**
 * 用量预估响应：前端据此展示 token、费用与是否需要二次确认。
 */
public record UsageEstimateResponse(
        Long paperId,
        String action,
        int sourceChars,
        int estimatedPromptTokens,
        int estimatedCompletionTokens,
        int estimatedTotalTokens,
        long estimatedCostMicros,
        String currency,
        String billSource,
        int thresholdTokens,
        boolean requiresConfirm,
        String modelName,
        int multiplierBp,
        boolean free
) {
}
