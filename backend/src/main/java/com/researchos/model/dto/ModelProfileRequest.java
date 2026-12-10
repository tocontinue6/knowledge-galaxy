package com.researchos.model.dto;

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
        @Min(0) Long inputPricePer1k,
        @Min(0) Long outputPricePer1k,
        Boolean isDefault
) {
}
