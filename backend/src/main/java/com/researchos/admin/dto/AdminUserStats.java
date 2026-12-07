package com.researchos.admin.dto;

/**
 * 管理端用户统计：总数、正常、禁用、导师认证数。
 */
public record AdminUserStats(
        long total,
        long active,
        long disabled,
        long mentors
) {
}
