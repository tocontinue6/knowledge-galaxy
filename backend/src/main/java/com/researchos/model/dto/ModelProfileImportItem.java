package com.researchos.model.dto;

import jakarta.validation.constraints.Size;

/**
 * 导入行：与导出格式对齐，不含密钥。
 * 字段校验由服务层逐行执行，避免一行不合格导致整批失败。
 */
public record ModelProfileImportItem(
        @Size(max = 64) String name,
        @Size(max = 32) String provider,
        @Size(max = 500) String baseUrl,
        @Size(max = 128) String modelName,
        /** 可选：外部系统导出可能自带 Key；平台自身导出永不包含密钥 */
        @Size(max = 512) String apiKey,
        Integer contextLength,
        Integer maxTokens,
        @Size(max = 255) String capabilityTags,
        Long inputPricePer1k,
        Long outputPricePer1k
) {
}
