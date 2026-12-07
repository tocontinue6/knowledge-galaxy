package com.researchos.admin.dto;

/**
 * 批量操作结果：updated 为实际生效数量，skipped 为跳过数量（含当前管理员、已注销或重复 ID）。
 */
public record AdminUserBatchResult(
        int updated,
        int skipped
) {
}
