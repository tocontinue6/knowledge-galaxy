package com.researchos.literature.dto;

import java.util.List;

/**
 * 按标识符批量导入汇总：逐项结果 + 成功/重复/失败计数。
 */
public record IdentifierImportResponse(
        List<IdentifierImportItemResult> results,
        int successCount,
        int duplicateCount,
        int failedCount
) {
}
