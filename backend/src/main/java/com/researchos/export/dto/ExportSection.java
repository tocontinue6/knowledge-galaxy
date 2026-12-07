package com.researchos.export.dto;

import java.util.List;

/**
 * 导出的一个数据分区，key 为机器可读标识，label 为中文分区名。
 */
public record ExportSection(
        String key,
        String label,
        List<ExportRow> rows
) {
}
