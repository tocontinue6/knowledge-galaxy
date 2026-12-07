package com.researchos.quota.dto;

import java.time.LocalDateTime;

/**
 * 用量流水条目，businessType 保留后端枚举值，由前端映射中文。
 */
public record QuotaUsageItem(
        Long id,
        String businessType,
        Integer amount,
        String modelName,
        String note,
        LocalDateTime createdAt
) {
}
