package com.researchos.quota.dto;

import java.time.LocalDate;

/**
 * 管理端额度总览行。未开通当月额度时 planCode/planName 为空，数值型字段为 0。
 */
public record AdminQuotaItem(
        Long userId,
        String email,
        String displayName,
        Long planId,
        String planCode,
        String planName,
        int monthlyQuota,
        int usedQuota,
        int remaining,
        LocalDate periodStart,
        LocalDate periodEnd,
        String status
) {
}
