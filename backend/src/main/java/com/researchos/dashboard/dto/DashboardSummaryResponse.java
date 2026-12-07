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
        List<TaskItem> pendingTasks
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
}
