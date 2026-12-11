package com.researchos.model.dto;

import jakarta.validation.constraints.Size;

/**
 * 拉取供应商模型列表。apiKey 为空且 profileId 非空时使用已保存的密钥。
 */
public record ModelProfileModelsRequest(
        @Size(max = 500) String baseUrl,
        @Size(max = 512) String apiKey,
        Long profileId
) {
}
