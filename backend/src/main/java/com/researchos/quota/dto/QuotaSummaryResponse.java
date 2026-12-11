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
        List<QuotaUsageItem> recentUsage,
        /** 每月平台模型免费 token 池，0 表示未启用 */
        int freeTokens,
        /** 当月平台模型已用 token 数 */
        long usedPlatformTokens,
        /** 免费池是否已用尽（仅提示，不阻断调用） */
        boolean freeTokensExhausted
) {
}
