package com.researchos.model.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 草稿连通性测试：保存前验证供应商地址、模型与 Key。
 * apiKey 为空且 profileId 非空时使用已保存的密钥（编辑场景）。
 */
public record ModelProfileDraftTestRequest(
        @NotBlank(message = "请选择 API 格式") @Size(max = 32) String provider,
        @Size(max = 500) String baseUrl,
        @NotBlank(message = "请填写模型 ID") @Size(max = 128) String modelName,
        @Size(max = 512) String apiKey,
        Long profileId,
        @Min(1) @Max(1_000_000) Integer maxTokens
) {
}
