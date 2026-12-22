package com.researchos.reference.dto;

import java.util.List;

/**
 * 批量学术检索结果汇总。
 */
public record ReferenceSearchBatchResponse(
        Long projectId,
        Long corePaperId,
        int total,
        int foundCount,
        int noMatchCount,
        int errorCount,
        List<ReferenceSearchItemResponse> items) {
}
