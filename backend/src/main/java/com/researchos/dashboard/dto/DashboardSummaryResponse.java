package com.researchos.dashboard.dto;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 科研工作台聚合结果。字段与前端 DashboardSummary 类型一一对应。
 * 保留原有统计字段以兼容旧调用，同时补充工作台所需的真实业务聚合数据。
 */
public record DashboardSummaryResponse(
        // 兼容原有字段
        long projectCount,
        long paperCount,
        long knowledgeCount,
        long pendingKnowledgeCount,
        long runningTaskCount,
        List<ProjectItem> recentProjects,
        List<TaskItem> pendingTasks,
        ReadingProgressItem lastReading,
        // 科研工作台字段
        long activeProjectCount,
        long archivedProjectCount,
        long pendingReadingCount,
        long pendingRelationCount,
        ReadingStats readingStats,
        ReviewStats knowledgeReviewStats,
        TaskStats taskStats,
        List<ProjectDetailItem> recentProjectDetails,
        List<ResourceItem> resourceDistribution,
        TrendSeries trends,
        List<ImportantTaskItem> importantTasks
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

    /** 最近一次记录过页码的阅读进度，用于工作台「继续上次阅读」与项目最近阅读展示 */
    public record ReadingProgressItem(
            Long paperId,
            Long projectId,
            String title,
            Integer lastReadPage,
            Integer pageCount,
            LocalDateTime updatedAt
    ) {
    }

    /** 文献阅读状态分布：未读 / 阅读中 / 已完成 */
    public record ReadingStats(
            long unread,
            long reading,
            long read,
            long total
    ) {
    }

    /** 知识审核状态分布：待审核 / 已通过 / 已驳回 */
    public record ReviewStats(
            long pending,
            long approved,
            long rejected,
            long total
    ) {
    }

    /** 系统任务状态分布：等待执行 / 执行中 / 已完成 / 执行失败 */
    public record TaskStats(
            long pending,
            long running,
            long completed,
            long failed,
            long total
    ) {
    }

    /** 最近访问项目详情：项目元信息 + 文献/知识数量 + 阅读分布 + 最近阅读论文 */
    public record ProjectDetailItem(
            Long id,
            String name,
            String status,
            LocalDateTime updatedAt,
            long paperCount,
            long knowledgeCount,
            ReadingStats readingStats,
            ReadingProgressItem lastReading
    ) {
    }

    /** 科研资源分布条目：按项目统计文献数量与知识数量 */
    public record ResourceItem(
            Long projectId,
            String name,
            long paperCount,
            long knowledgeCount
    ) {
    }

    /** 近 7 天真实新增趋势，按日期升序对齐 */
    public record TrendSeries(
            List<String> dates,
            List<Long> projectAdds,
            List<Long> paperAdds,
            List<Long> knowledgeAdds
    ) {
    }

    /** 需要用户关注的系统任务（执行中、等待执行或近 7 天失败） */
    public record ImportantTaskItem(
            Long id,
            Long projectId,
            String projectName,
            String taskType,
            Long businessId,
            String status,
            Integer progress,
            String errorMessage,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
    }

    /** 通用状态计数行，用于分组聚合查询 */
    public record StatusCount(
            String status,
            long count
    ) {
    }

    /** 项目维度计数行 */
    public record ProjectCount(
            Long projectId,
            long count
    ) {
    }

    /** 项目维度状态计数行 */
    public record ProjectStatusCount(
            Long projectId,
            String status,
            long count
    ) {
    }

    /** 按天计数行，用于近 7 天真实趋势 */
    public record DayCount(
            LocalDate day,
            long count
    ) {
    }
}
