package com.researchos.settings.dto;

/**
 * 任务清理结果：removed 为本次软删除的终态任务数。
 */
public record TaskCleanupResponse(int removed, int retentionDays) {
}
