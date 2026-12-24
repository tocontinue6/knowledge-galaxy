package com.researchos.reference.dto;

import java.util.List;

/**
 * 批量确认纳入结果：逐条返回是否纳入、复用已有论文或下载失败原因。
 */
public record ReferenceIncludeBatchResponse(
        Long projectId,
        Long corePaperId,
        int total,
        int includedCount,
        int reusedCount,
        int pendingCount,
        int failedCount,
        List<ReferenceIncludeItemResponse> items) {
}
