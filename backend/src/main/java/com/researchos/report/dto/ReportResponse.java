package com.researchos.report.dto;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 分析报告详情。content 为结构化对象，来源 ID 供前端跳转关联论文/知识节点。
 */
public record ReportResponse(
        Long id,
        Long projectId,
        String reportType,
        String title,
        List<Long> sourceIds,
        Object content,
        String remark,
        String status,
        String modelName,
        Integer version,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
}
