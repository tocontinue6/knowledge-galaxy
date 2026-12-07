package com.researchos.export.dto;

/**
 * 导出行：所有被导出实体统一压平成同一形状，三种格式共用一份数据，
 * 避免为每种格式各写一套组装逻辑。
 */
public record ExportRow(
        Long id,
        String title,
        String detail,
        String status,
        String content
) {
}
