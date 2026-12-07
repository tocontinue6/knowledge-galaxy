package com.researchos.export.dto;

import java.util.List;

/**
 * 项目导出包：项目基本信息 + 导出时间 + 全部数据分区。
 * 时间统一用已格式化的字符串，避免 JSON 序列化依赖 java.time 模块配置。
 */
public record ProjectExportBundle(
        ProjectSummary project,
        String exportedAt,
        List<ExportSection> sections
) {

    /**
     * 项目基本信息快照，只含调度字段，不含归属与版本号。
     */
    public record ProjectSummary(
            Long id,
            String name,
            String description,
            String researchField,
            String status,
            String startDate,
            String endDate
    ) {
    }
}
