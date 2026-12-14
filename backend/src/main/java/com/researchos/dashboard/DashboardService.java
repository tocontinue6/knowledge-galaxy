package com.researchos.dashboard;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.researchos.dashboard.dto.DashboardSummaryResponse;
import com.researchos.dashboard.mapper.DashboardMapper;
import com.researchos.project.Project;
import com.researchos.project.mapper.ProjectMapper;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 仪表盘聚合：计数 + 最近项目 + 待处理任务。
 */
@Service
public class DashboardService {

    private static final int RECENT_LIMIT = 5;

    private final DashboardMapper dashboardMapper;
    private final ProjectMapper projectMapper;

    public DashboardService(DashboardMapper dashboardMapper, ProjectMapper projectMapper) {
        this.dashboardMapper = dashboardMapper;
        this.projectMapper = projectMapper;
    }

    public DashboardSummaryResponse summary(Long userId) {
        List<Project> recent = projectMapper.selectList(new LambdaQueryWrapper<Project>()
                .eq(Project::getUserId, userId)
                .eq(Project::getDeleted, 0L)
                .orderByDesc(Project::getUpdatedAt)
                .last("LIMIT " + RECENT_LIMIT));

        List<DashboardSummaryResponse.ProjectItem> recentProjects = recent.stream()
                .map(p -> new DashboardSummaryResponse.ProjectItem(p.getId(), p.getName(), p.getStatus(),
                        p.getUpdatedAt()))
                .toList();

        return new DashboardSummaryResponse(
                dashboardMapper.countProjects(userId),
                dashboardMapper.countPapers(userId),
                dashboardMapper.countKnowledge(userId),
                dashboardMapper.countPendingKnowledge(userId),
                dashboardMapper.countRunningTasks(userId),
                recentProjects,
                dashboardMapper.listPendingTasks(userId),
                dashboardMapper.findLastReading(userId));
    }
}
