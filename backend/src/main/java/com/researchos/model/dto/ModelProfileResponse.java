package com.researchos.model.dto;

import java.time.LocalDateTime;

/**
 * 模型档案响应：只返回掩码与是否已配置，永不返回密钥明文或密文。
 */
public record ModelProfileResponse(
        Long id,
        Long userId,
        boolean platform,
        String name,
        String provider,
        String baseUrl,
        String modelName,
        String keyMask,
        boolean hasKey,
        Long inputPricePer1k,
        Long outputPricePer1k,
        boolean isDefault,
        String status,
        LocalDateTime lastTestedAt,
        LocalDateTime createdAt
) {
}
