package com.researchos.importer.dto;

import java.util.List;

/**
 * 批量导入汇总：总行数与成功/重复/失败计数，rows 保留逐行回执。
 */
public record BatchImportResponse(
        String type,
        int total,
        int success,
        int duplicate,
        int invalid,
        List<BatchImportRowResult> rows
) {
}
