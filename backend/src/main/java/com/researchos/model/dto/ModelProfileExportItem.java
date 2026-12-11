package com.researchos.model.dto;

/**
 * 导出条目：只含可公开的配置信息，绝不含密钥、掩码、默认或状态。
 */
public record ModelProfileExportItem(
        String name,
        String provider,
        String baseUrl,
        String modelName,
        Integer contextLength,
        Integer maxTokens,
        String capabilityTags,
        Long inputPricePer1k,
        Long outputPricePer1k
) {
}
