package com.researchos.quota.dto;

import jakarta.validation.constraints.Min;

/**
 * 管理端调整额度请求：planId 与 monthlyQuota 均可缺省，
 * 只给 planId 时按该套餐默认额度重置当月额度；只给 monthlyQuota 时保留原套餐。
 */
public record AdminQuotaUpdateRequest(
        Long planId,

        @Min(value = 0, message = "月度额度不能为负数")
        Integer monthlyQuota
) {
}
