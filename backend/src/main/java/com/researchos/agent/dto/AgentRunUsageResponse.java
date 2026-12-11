package com.researchos.agent.dto;

/**
 * 运行用量视图：只展示 token、费用与计费来源，不暴露模型内部细节。
 */
public record AgentRunUsageResponse(
        Integer promptTokens,
        Integer completionTokens,
        Long costMicros,
        String billSource,
        String modelName,
        boolean fallback
) {
}
