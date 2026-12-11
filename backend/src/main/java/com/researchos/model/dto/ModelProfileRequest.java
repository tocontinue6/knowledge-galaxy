package com.researchos.model.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 模型档案新建/更新请求。apiKey 更新时留空表示沿用旧密钥。
 * 价格单位为「微分 / 千 token」，仅用于用量预估展示。
 */
public record ModelProfileRequest(
        @NotBlank @Size(max = 64) String name,
        @NotBlank @Size(max = 32) String provider,
        @Size(max = 500) String baseUrl,
        @NotBlank @Size(max = 128) String modelName,
        @Size(max = 512) String apiKey,
        @Min(1) @Max(10_000_000) Integer contextLength,
        @Min(1) @Max(1_000_000) Integer maxTokens,
        /** 能力标签，逗号分隔：reasoning,vision,tool,long-context */
        @Size(max = 255) String capabilityTags,
        @Min(0) Long inputPricePer1k,
        @Min(0) Long outputPricePer1k,
        /** 向量模型名：仅当 useForEmbedding=true 时必填，如 text-embedding-v4 */
        @Size(max = 128) String embeddingModelName,
        /** 向量维度：必须与服务端返回一致，切换后需重建向量 */
        Integer embeddingDim,
        /** 是否把该档案同时用作检索向量来源（每用户仅一条生效） */
        Boolean useForEmbedding,
        Boolean isDefault
) {
}
