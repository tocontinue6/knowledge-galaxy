package com.researchos.quota.dto;

import java.time.LocalDate;
import java.util.List;

/**
 * 我的额度响应。remaining 为 monthlyQuota - usedQuota，最小为 0。
 */
public record QuotaSummaryResponse(
        Long planId,
        String planCode,
        String planName,
        int monthlyQuota,
        int usedQuota,
        int remaining,
        LocalDate periodStart,
        LocalDate periodEnd,
        List<QuotaUsageItem> recentUsage
) {
}
