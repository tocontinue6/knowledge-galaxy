package com.researchos.dashboard.dto;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 仪表盘聚合结果。字段与前端 DashboardSummary 类型一一对应。
 */
public record DashboardSummaryResponse(
        long projectCount,
        long paperCount,
        long knowledgeCount,
        long pendingKnowledgeCount,
        long runningTaskCount,
        List<ProjectItem> recentProjects,
        List<TaskItem> pendingTasks,
        ReadingProgressItem lastReading
) {

    public record ProjectItem(
            Long id,
            String name,
            String status,
            LocalDateTime updatedAt
    ) {
    }

    public record TaskItem(
            Long id,
            String title,
            String status,
            LocalDateTime createdAt
    ) {
    }

    /** 最近一次记录过页码的阅读进度，用于仪表盘待处理任务展示 */
    public record ReadingProgressItem(
            Long paperId,
            Long projectId,
            String title,
            Integer lastReadPage,
            Integer pageCount,
            LocalDateTime updatedAt
    ) {
    }
}
