package com.researchos.dashboard;

import com.researchos.dashboard.dto.DashboardSummaryResponse;
import com.researchos.dashboard.mapper.DashboardMapper;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 科研工作台聚合：核心统计、最近访问项目、待处理事项、科研资源分布与近 7 天真实趋势。
 * 所有数据均来自当前用户的真实业务表，不使用硬编码或模拟统计。
 */
@Service
public class DashboardService {

    private static final int RECENT_LIMIT = 5;
    private static final int RESOURCE_LIMIT = 10;
    private static final int IMPORTANT_TASK_LIMIT = 6;
    private static final int TREND_DAYS = 7;

    private final DashboardMapper dashboardMapper;

    public DashboardService(DashboardMapper dashboardMapper) {
        this.dashboardMapper = dashboardMapper;
    }

    public DashboardSummaryResponse summary(Long userId) {
        long activeProjectCount = dashboardMapper.countProjects(userId);
        long archivedProjectCount = dashboardMapper.countArchivedProjects(userId);
        long paperCount = dashboardMapper.countPapers(userId);
        long knowledgeCount = dashboardMapper.countKnowledge(userId);

        List<DashboardSummaryResponse.ProjectItem> recent =
                dashboardMapper.listRecentProjectRows(userId, RECENT_LIMIT);
        List<DashboardSummaryResponse.ProjectDetailItem> recentProjectDetails =
                buildRecentProjectDetails(recent);

        DashboardSummaryResponse.ReadingStats readingStats =
                toReadingStats(toStatusMap(dashboardMapper.listReadingStatusCounts(userId)));
        DashboardSummaryResponse.ReviewStats knowledgeReviewStats =
                toReviewStats(toStatusMap(dashboardMapper.listKnowledgeReviewCounts(userId)));
        DashboardSummaryResponse.TaskStats taskStats =
                toTaskStats(toStatusMap(dashboardMapper.listTaskStatusCounts(userId)));

        long pendingRelationCount = dashboardMapper.countPendingRelations(userId);
        List<DashboardSummaryResponse.ResourceItem> resourceDistribution =
                dashboardMapper.listResourceDistribution(userId, RESOURCE_LIMIT);
        List<DashboardSummaryResponse.ImportantTaskItem> importantTasks =
                dashboardMapper.listImportantTasks(userId, IMPORTANT_TASK_LIMIT);
        DashboardSummaryResponse.TrendSeries trends = buildTrends(userId);

        return new DashboardSummaryResponse(
                activeProjectCount,
                paperCount,
                knowledgeCount,
                knowledgeReviewStats.pending(),
                dashboardMapper.countRunningTasks(userId),
                recent,
                dashboardMapper.listPendingTasks(userId),
                dashboardMapper.findLastReading(userId),
                activeProjectCount,
                archivedProjectCount,
                readingStats.unread(),
                pendingRelationCount,
                readingStats,
                knowledgeReviewStats,
                taskStats,
                recentProjectDetails,
                resourceDistribution,
                trends,
                importantTasks);
    }

    /** 批量聚合最近项目的文献数、知识数、阅读分布与最近阅读论文，避免逐项目 N+1 查询 */
    private List<DashboardSummaryResponse.ProjectDetailItem> buildRecentProjectDetails(
            List<DashboardSummaryResponse.ProjectItem> recent) {
        if (recent.isEmpty()) {
            return List.of();
        }
        List<Long> ids = recent.stream().map(DashboardSummaryResponse.ProjectItem::id).toList();
        Map<Long, Long> paperCounts = toProjectCountMap(dashboardMapper.countPapersByProjects(ids));
        Map<Long, Long> knowledgeCounts = toProjectCountMap(dashboardMapper.countKnowledgeByProjects(ids));
        Map<Long, Map<String, Long>> readingByProject = new HashMap<>();
        for (DashboardSummaryResponse.ProjectStatusCount row
                : dashboardMapper.countReadingStatusByProjects(ids)) {
            readingByProject
                    .computeIfAbsent(row.projectId(), key -> new HashMap<>())
                    .put(row.status(), row.count());
        }
        Map<Long, DashboardSummaryResponse.ReadingProgressItem> lastReadings = new HashMap<>();
        for (DashboardSummaryResponse.ReadingProgressItem item
                : dashboardMapper.findLatestReadingsByProjects(ids)) {
            lastReadings.putIfAbsent(item.projectId(), item);
        }
        return recent.stream()
                .map(project -> new DashboardSummaryResponse.ProjectDetailItem(
                        project.id(),
                        project.name(),
                        project.status(),
                        project.updatedAt(),
                        paperCounts.getOrDefault(project.id(), 0L),
                        knowledgeCounts.getOrDefault(project.id(), 0L),
                        toReadingStats(readingByProject.getOrDefault(project.id(), Map.of())),
                        lastReadings.get(project.id())))
                .toList();
    }

    /** 近 7 天真实新增趋势（项目、项目文献关联、知识条目），无记录的日期补 0 */
    private DashboardSummaryResponse.TrendSeries buildTrends(Long userId) {
        LocalDate today = LocalDate.now();
        LocalDate startDate = today.minusDays(TREND_DAYS - 1);
        LocalDateTime start = startDate.atStartOfDay();
        Map<LocalDate, Long> projectAdds = toDayMap(dashboardMapper.countProjectAddsByDay(userId, start));
        Map<LocalDate, Long> paperAdds = toDayMap(dashboardMapper.countPaperAddsByDay(userId, start));
        Map<LocalDate, Long> knowledgeAdds =
                toDayMap(dashboardMapper.countKnowledgeAddsByDay(userId, start));

        List<String> dates = new ArrayList<>(TREND_DAYS);
        List<Long> projectSeries = new ArrayList<>(TREND_DAYS);
        List<Long> paperSeries = new ArrayList<>(TREND_DAYS);
        List<Long> knowledgeSeries = new ArrayList<>(TREND_DAYS);
        for (int i = 0; i < TREND_DAYS; i++) {
            LocalDate day = startDate.plusDays(i);
            dates.add(String.format("%02d-%02d", day.getMonthValue(), day.getDayOfMonth()));
            projectSeries.add(projectAdds.getOrDefault(day, 0L));
            paperSeries.add(paperAdds.getOrDefault(day, 0L));
            knowledgeSeries.add(knowledgeAdds.getOrDefault(day, 0L));
        }
        return new DashboardSummaryResponse.TrendSeries(dates, projectSeries, paperSeries, knowledgeSeries);
    }

    private static Map<String, Long> toStatusMap(List<DashboardSummaryResponse.StatusCount> rows) {
        Map<String, Long> map = new HashMap<>();
        for (DashboardSummaryResponse.StatusCount row : rows) {
            if (row.status() != null) {
                map.put(row.status(), row.count());
            }
        }
        return map;
    }

    private static Map<Long, Long> toProjectCountMap(List<DashboardSummaryResponse.ProjectCount> rows) {
        Map<Long, Long> map = new HashMap<>();
        for (DashboardSummaryResponse.ProjectCount row : rows) {
            map.put(row.projectId(), row.count());
        }
        return map;
    }

    private static Map<LocalDate, Long> toDayMap(List<DashboardSummaryResponse.DayCount> rows) {
        Map<LocalDate, Long> map = new HashMap<>();
        for (DashboardSummaryResponse.DayCount row : rows) {
            if (row.day() != null) {
                map.put(row.day(), row.count());
            }
        }
        return map;
    }

    private static DashboardSummaryResponse.ReadingStats toReadingStats(Map<String, Long> counts) {
        long unread = counts.getOrDefault("UNREAD", 0L);
        long reading = counts.getOrDefault("READING", 0L);
        long read = counts.getOrDefault("READ", 0L);
        return new DashboardSummaryResponse.ReadingStats(unread, reading, read, unread + reading + read);
    }

    private static DashboardSummaryResponse.ReviewStats toReviewStats(Map<String, Long> counts) {
        long pending = counts.getOrDefault("PENDING", 0L);
        long approved = counts.getOrDefault("APPROVED", 0L);
        long rejected = counts.getOrDefault("REJECTED", 0L);
        return new DashboardSummaryResponse.ReviewStats(
                pending, approved, rejected, pending + approved + rejected);
    }

    private static DashboardSummaryResponse.TaskStats toTaskStats(Map<String, Long> counts) {
        long pending = counts.getOrDefault("PENDING", 0L);
        long running = counts.getOrDefault("RUNNING", 0L);
        long completed = counts.getOrDefault("COMPLETED", 0L);
        long failed = counts.getOrDefault("FAILED", 0L);
        return new DashboardSummaryResponse.TaskStats(
                pending, running, completed, failed, pending + running + completed + failed);
    }
}
