package com.researchos.reference.dto;

import java.util.List;

/**
 * 引用论文文件与状态一致性报告。
 */
public record ReferenceConsistencyReportResponse(
        Long projectId,
        Long corePaperId,
        int totalReferences,
        int successReferences,
        int consistentReferences,
        int fixedCount,
        boolean repaired,
        List<ReferenceConsistencyIssueResponse> issues) {
}
