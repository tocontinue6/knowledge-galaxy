package com.researchos.quota.dto;

import java.math.BigDecimal;

/**
 * AI 套餐响应。active 表达是否可被订阅，删除为软删除。
 */
public record PlanResponse(
        Long id,
        String code,
        String name,
        String description,
        Integer monthlyQuota,
        BigDecimal price,
        boolean active,
        Integer sortNo
) {
}
