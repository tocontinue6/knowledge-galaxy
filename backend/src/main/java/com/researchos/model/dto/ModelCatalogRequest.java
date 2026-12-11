package com.researchos.model.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 平台模型目录新建/编辑请求：价格单位为「微分 / 千 token」，倍率为万分比。
 */
public record ModelCatalogRequest(
        @NotBlank @Size(max = 128) String modelName,
        @NotBlank @Size(max = 64) String displayName,
        @NotBlank @Size(max = 32) String provider,
        @Size(max = 128) String capabilityTags,
        @Min(1) @Max(2_000_000) Integer contextLength,
        @Min(0) Long inputPricePer1k,
        @Min(0) Long outputPricePer1k,
        @Min(1) @Max(100_000) Integer multiplierBp,
        @NotNull Boolean free,
        @NotNull Boolean active,
        Integer sortNo,
        @Size(max = 255) String remark
) {
}
