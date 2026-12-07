package com.researchos.search;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.researchos.collab.GroupMember;
import com.researchos.collab.ResearchGroup;
import com.researchos.collab.mapper.GroupMemberMapper;
import com.researchos.collab.mapper.ResearchGroupMapper;
import com.researchos.insight.ResearchGap;
import com.researchos.insight.mapper.ResearchGapMapper;
import com.researchos.knowledge.KnowledgeItem;
import com.researchos.knowledge.mapper.KnowledgeItemMapper;
import com.researchos.literature.dto.PaperListRow;
import com.researchos.literature.mapper.ProjectPaperMapper;
import com.researchos.project.Project;
import com.researchos.project.mapper.ProjectMapper;
import com.researchos.research.ResearchAchievement;
import com.researchos.research.ResearchDataset;
import com.researchos.research.ResearchExperiment;
import com.researchos.research.ResearchIdea;
import com.researchos.research.ResearchModel;
import com.researchos.research.mapper.ResearchAchievementMapper;
import com.researchos.research.mapper.ResearchDatasetMapper;
import com.researchos.research.mapper.ResearchExperimentMapper;
import com.researchos.research.mapper.ResearchIdeaMapper;
import com.researchos.research.mapper.ResearchModelMapper;
import com.researchos.search.dto.SearchGroup;
import com.researchos.search.dto.SearchItem;
import com.researchos.search.dto.SearchResponse;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 全局搜索用例：聚合项目、文献、知识、科研空白、想法、数据集、模型、实验、成果、小组。
 * 权限边界：
 * 1) 项目 / 知识 / 科研资产只查当前用户名下项目，ADMIN 不限；
 * 2) 文献复用 ProjectPaperMapper.selectAccessiblePapers 的既有可访问逻辑；
 * 3) 小组只查 PUBLIC+ACTIVE 或本人为成员的小组，不按项目归属。
 * 各资源均复用既有实体 Mapper，不重复实现一套权限 SQL。
 */
@Service
public class SearchService {

    private static final int DEFAULT_LIMIT = 5;
    private static final int MAX_LIMIT = 20;

    /** 后端枚举值到中文标签的映射，未知值原样展示 */
    private static final Map<String, String> CODE_LABELS = Map.ofEntries(
            Map.entry("FINDING", "研究发现"),
            Map.entry("METHOD", "研究方法"),
            Map.entry("DATA", "数据"),
            Map.entry("CONCEPT", "概念"),
            Map.entry("RESEARCH_GAP", "科研空白"),
            Map.entry("INNOVATION_IDEA", "创新思路"),
            Map.entry("PENDING", "待审核"),
            Map.entry("APPROVED", "已通过"),
            Map.entry("REJECTED", "已驳回"),
            Map.entry("DRAFT", "草稿"),
            Map.entry("CONFIRMED", "已确认"),
            Map.entry("PLANNED", "计划中"),
            Map.entry("RUNNING", "进行中"),
            Map.entry("COMPLETED", "已完成"),
            Map.entry("FAILED", "失败"),
            Map.entry("ACTIVE", "进行中"),
            Map.entry("ARCHIVED", "已归档"),
            Map.entry("PRIVATE", "私有"),
            Map.entry("PUBLIC", "公开"),
            Map.entry("PAPER", "论文"),
            Map.entry("PATENT", "专利"),
            Map.entry("AWARD", "奖项"),
            Map.entry("SOFTWARE", "软件"),
            Map.entry("IN_PROGRESS", "进行中"),
            Map.entry("OPEN", "招募中"),
            Map.entry("CLOSED", "已关闭"),
            Map.entry("PAUSED", "已暂停"));

    private final ProjectMapper projectMapper;
    private final KnowledgeItemMapper knowledgeItemMapper;
    private final ResearchGapMapper researchGapMapper;
    private final ProjectPaperMapper projectPaperMapper;
    private final ResearchIdeaMapper researchIdeaMapper;
    private final ResearchDatasetMapper researchDatasetMapper;
    private final ResearchModelMapper researchModelMapper;
    private final ResearchExperimentMapper researchExperimentMapper;
    private final ResearchAchievementMapper researchAchievementMapper;
    private final ResearchGroupMapper researchGroupMapper;
    private final GroupMemberMapper groupMemberMapper;

    public SearchService(ProjectMapper projectMapper, KnowledgeItemMapper knowledgeItemMapper,
                         ResearchGapMapper researchGapMapper, ProjectPaperMapper projectPaperMapper,
                         ResearchIdeaMapper researchIdeaMapper, ResearchDatasetMapper researchDatasetMapper,
                         ResearchModelMapper researchModelMapper, ResearchExperimentMapper researchExperimentMapper,
                         ResearchAchievementMapper researchAchievementMapper,
                         ResearchGroupMapper researchGroupMapper, GroupMemberMapper groupMemberMapper) {
        this.projectMapper = projectMapper;
        this.knowledgeItemMapper = knowledgeItemMapper;
        this.researchGapMapper = researchGapMapper;
        this.projectPaperMapper = projectPaperMapper;
        this.researchIdeaMapper = researchIdeaMapper;
        this.researchDatasetMapper = researchDatasetMapper;
        this.researchModelMapper = researchModelMapper;
        this.researchExperimentMapper = researchExperimentMapper;
        this.researchAchievementMapper = researchAchievementMapper;
        this.researchGroupMapper = researchGroupMapper;
        this.groupMemberMapper = groupMemberMapper;
    }

    public SearchResponse search(Long userId, String roleCode, String keyword, Integer limit) {
        String trimmed = keyword == null ? "" : keyword.trim();
        int safeLimit = normalizeLimit(limit);
        if (trimmed.isEmpty()) {
            return new SearchResponse("", List.of());
        }
        boolean admin = "ADMIN".equals(roleCode);
        List<Long> projectIds = admin ? List.of() : ownProjectIds(userId);
        // 非管理员且没有任何项目时，项目域资源一定为空，直接跳过，避免生成空的 IN 条件
        boolean projectScopeAvailable = admin || !projectIds.isEmpty();

        List<SearchGroup> groups = new ArrayList<>();
        if (projectScopeAvailable) {
            addGroup(groups, "PROJECT", "项目", searchProjects(userId, admin, trimmed, safeLimit));
            addGroup(groups, "KNOWLEDGE", "知识", searchKnowledge(projectIds, admin, trimmed, safeLimit));
            addGroup(groups, "GAP", "科研空白", searchGaps(projectIds, admin, trimmed, safeLimit));
            addGroup(groups, "IDEA", "科研想法", searchIdeas(projectIds, admin, trimmed, safeLimit));
            addGroup(groups, "DATASET", "数据集", searchDatasets(projectIds, admin, trimmed, safeLimit));
            addGroup(groups, "MODEL", "模型与算法", searchModels(projectIds, admin, trimmed, safeLimit));
            addGroup(groups, "EXPERIMENT", "实验记录", searchExperiments(projectIds, admin, trimmed, safeLimit));
            addGroup(groups, "ACHIEVEMENT", "科研成果",
                    searchAchievements(projectIds, admin, trimmed, safeLimit));
        }
        addGroup(groups, "PAPER", "文献", searchPapers(userId, admin, trimmed, safeLimit));
        addGroup(groups, "GROUP", "科研小组", searchGroups(userId, trimmed, safeLimit));
        return new SearchResponse(trimmed, groups);
    }

    /** 当前用户可见的项目 ID：ADMIN 返回空列表并由调用方以 admin 标志放开范围 */
    public List<Long> ownProjectIds(Long userId) {
        return projectMapper.selectList(new LambdaQueryWrapper<Project>()
                        .eq(Project::getUserId, userId)
                        .eq(Project::getDeleted, 0L))
                .stream().map(Project::getId).toList();
    }

    private List<SearchItem> searchProjects(Long userId, boolean admin, String keyword, int limit) {
        LambdaQueryWrapper<Project> wrapper = new LambdaQueryWrapper<Project>()
                .eq(Project::getDeleted, 0L)
                .eq(!admin, Project::getUserId, userId)
                .and(w -> w.like(Project::getName, keyword).or().like(Project::getDescription, keyword))
                .orderByDesc(Project::getId)
                .last("LIMIT " + limit);
        return projectMapper.selectList(wrapper).stream()
                .map(project -> new SearchItem(project.getId(), project.getName(),
                        joinNonBlank(label(project.getResearchField()), label(project.getStatus())),
                        project.getId(), "/projects/" + project.getId() + "/overview"))
                .toList();
    }

    private List<SearchItem> searchKnowledge(List<Long> projectIds, boolean admin, String keyword, int limit) {
        LambdaQueryWrapper<KnowledgeItem> wrapper = new LambdaQueryWrapper<KnowledgeItem>()
                .eq(KnowledgeItem::getDeleted, 0L)
                .in(!admin, KnowledgeItem::getProjectId, projectIds)
                .and(w -> w.like(KnowledgeItem::getTitle, keyword).or().like(KnowledgeItem::getContent, keyword))
                .orderByDesc(KnowledgeItem::getId)
                .last("LIMIT " + limit);
        return knowledgeItemMapper.selectList(wrapper).stream()
                .map(item -> new SearchItem(item.getId(), item.getTitle(),
                        joinNonBlank(label(item.getKnowledgeType()), label(item.getReviewStatus())),
                        item.getProjectId(), "/knowledge/" + item.getId()))
                .toList();
    }

    private List<SearchItem> searchGaps(List<Long> projectIds, boolean admin, String keyword, int limit) {
        LambdaQueryWrapper<ResearchGap> wrapper = new LambdaQueryWrapper<ResearchGap>()
                .eq(ResearchGap::getDeleted, 0L)
                .in(!admin, ResearchGap::getProjectId, projectIds)
                .and(w -> w.like(ResearchGap::getTitle, keyword).or().like(ResearchGap::getDescription, keyword))
                .orderByDesc(ResearchGap::getId)
                .last("LIMIT " + limit);
        return researchGapMapper.selectList(wrapper).stream()
                .map(gap -> new SearchItem(gap.getId(), gap.getTitle(),
                        joinNonBlank(label(gap.getGapType()), label(gap.getStatus())),
                        gap.getProjectId(), projectRoute(gap.getProjectId())))
                .toList();
    }

    private List<SearchItem> searchIdeas(List<Long> projectIds, boolean admin, String keyword, int limit) {
        LambdaQueryWrapper<ResearchIdea> wrapper = new LambdaQueryWrapper<ResearchIdea>()
                .eq(ResearchIdea::getDeleted, 0L)
                .in(!admin, ResearchIdea::getProjectId, projectIds)
                .and(w -> w.like(ResearchIdea::getTitle, keyword).or().like(ResearchIdea::getContent, keyword))
                .orderByDesc(ResearchIdea::getId)
                .last("LIMIT " + limit);
        return researchIdeaMapper.selectList(wrapper).stream()
                .map(idea -> new SearchItem(idea.getId(), idea.getTitle(), label(idea.getStatus()),
                        idea.getProjectId(), projectRoute(idea.getProjectId())))
                .toList();
    }

    private List<SearchItem> searchDatasets(List<Long> projectIds, boolean admin, String keyword, int limit) {
        LambdaQueryWrapper<ResearchDataset> wrapper = new LambdaQueryWrapper<ResearchDataset>()
                .eq(ResearchDataset::getDeleted, 0L)
                .in(!admin, ResearchDataset::getProjectId, projectIds)
                .and(w -> w.like(ResearchDataset::getName, keyword).or()
                        .like(ResearchDataset::getDescription, keyword))
                .orderByDesc(ResearchDataset::getId)
                .last("LIMIT " + limit);
        return researchDatasetMapper.selectList(wrapper).stream()
                .map(dataset -> new SearchItem(dataset.getId(), dataset.getName(),
                        joinNonBlank(label(dataset.getDataType()), label(dataset.getVisibility())),
                        dataset.getProjectId(), projectRoute(dataset.getProjectId())))
                .toList();
    }

    private List<SearchItem> searchModels(List<Long> projectIds, boolean admin, String keyword, int limit) {
        LambdaQueryWrapper<ResearchModel> wrapper = new LambdaQueryWrapper<ResearchModel>()
                .eq(ResearchModel::getDeleted, 0L)
                .in(!admin, ResearchModel::getProjectId, projectIds)
                .and(w -> w.like(ResearchModel::getName, keyword).or().like(ResearchModel::getPrinciple, keyword))
                .orderByDesc(ResearchModel::getId)
                .last("LIMIT " + limit);
        return researchModelMapper.selectList(wrapper).stream()
                .map(model -> new SearchItem(model.getId(), model.getName(), label(model.getCategory()),
                        model.getProjectId(), projectRoute(model.getProjectId())))
                .toList();
    }

    private List<SearchItem> searchExperiments(List<Long> projectIds, boolean admin, String keyword, int limit) {
        LambdaQueryWrapper<ResearchExperiment> wrapper = new LambdaQueryWrapper<ResearchExperiment>()
                .eq(ResearchExperiment::getDeleted, 0L)
                .in(!admin, ResearchExperiment::getProjectId, projectIds)
                .and(w -> w.like(ResearchExperiment::getName, keyword).or()
                        .like(ResearchExperiment::getObjective, keyword)
                        .or().like(ResearchExperiment::getResultSummary, keyword))
                .orderByDesc(ResearchExperiment::getId)
                .last("LIMIT " + limit);
        return researchExperimentMapper.selectList(wrapper).stream()
                .map(experiment -> new SearchItem(experiment.getId(), experiment.getName(),
                        label(experiment.getStatus()), experiment.getProjectId(),
                        projectRoute(experiment.getProjectId())))
                .toList();
    }

    private List<SearchItem> searchAchievements(List<Long> projectIds, boolean admin, String keyword, int limit) {
        LambdaQueryWrapper<ResearchAchievement> wrapper = new LambdaQueryWrapper<ResearchAchievement>()
                .eq(ResearchAchievement::getDeleted, 0L)
                .in(!admin, ResearchAchievement::getProjectId, projectIds)
                .and(w -> w.like(ResearchAchievement::getTitle, keyword).or()
                        .like(ResearchAchievement::getDescription, keyword))
                .orderByDesc(ResearchAchievement::getId)
                .last("LIMIT " + limit);
        return researchAchievementMapper.selectList(wrapper).stream()
                .map(achievement -> new SearchItem(achievement.getId(), achievement.getTitle(),
                        joinNonBlank(label(achievement.getAchievementType()), label(achievement.getStatus())),
                        achievement.getProjectId(), projectRoute(achievement.getProjectId())))
                .toList();
    }

    private List<SearchItem> searchPapers(Long userId, boolean admin, String keyword, int limit) {
        Long scopeUserId = admin ? null : userId;
        IPage<PaperListRow> page = projectPaperMapper.selectAccessiblePapers(
                new Page<>(1, limit), scopeUserId, keyword);
        return page.getRecords().stream()
                .map(row -> new SearchItem(row.getId(), row.getTitle(),
                        joinNonBlank(row.getPublicationYear() == null ? null : row.getPublicationYear() + " 年",
                                row.getJournal()),
                        null, "/literature/" + row.getId()))
                .toList();
    }

    /**
     * 小组可见范围：PUBLIC+ACTIVE 对全员可见，本人为成员的小组（含私有）同样可见。
     */
    private List<SearchItem> searchGroups(Long userId, String keyword, int limit) {
        List<Long> memberGroupIds = groupMemberMapper.selectList(new LambdaQueryWrapper<GroupMember>()
                        .eq(GroupMember::getUserId, userId)
                        .eq(GroupMember::getStatus, "ACTIVE")
                        .eq(GroupMember::getDeleted, 0L))
                .stream().map(GroupMember::getGroupId).toList();
        LambdaQueryWrapper<ResearchGroup> wrapper = new LambdaQueryWrapper<ResearchGroup>()
                .eq(ResearchGroup::getDeleted, 0L)
                .eq(ResearchGroup::getStatus, "ACTIVE")
                .and(w -> {
                    w.eq(ResearchGroup::getVisibility, "PUBLIC");
                    if (!memberGroupIds.isEmpty()) {
                        w.or().in(ResearchGroup::getId, memberGroupIds);
                    }
                })
                .and(w -> w.like(ResearchGroup::getName, keyword)
                        .or().like(ResearchGroup::getResearchFields, keyword)
                        .or().like(ResearchGroup::getDescription, keyword))
                .orderByDesc(ResearchGroup::getId)
                .last("LIMIT " + limit);
        return researchGroupMapper.selectList(wrapper).stream()
                .map(group -> new SearchItem(group.getId(), group.getName(), group.getResearchFields(),
                        null, "/explore?tab=groups"))
                .toList();
    }

    private void addGroup(List<SearchGroup> groups, String type, String label, List<SearchItem> items) {
        if (!items.isEmpty()) {
            groups.add(new SearchGroup(type, label, items));
        }
    }

    private String projectRoute(Long projectId) {
        return projectId == null ? "/explore" : "/projects/" + projectId + "/overview";
    }

    private int normalizeLimit(Integer limit) {
        if (limit == null) {
            return DEFAULT_LIMIT;
        }
        return Math.min(Math.max(limit, 1), MAX_LIMIT);
    }

    private String label(String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        return CODE_LABELS.getOrDefault(code, code);
    }

    private String joinNonBlank(String... values) {
        StringBuilder builder = new StringBuilder();
        for (String value : values) {
            if (value == null || value.isBlank()) {
                continue;
            }
            if (builder.length() > 0) {
                builder.append(" · ");
            }
            builder.append(value);
        }
        return builder.length() == 0 ? null : builder.toString();
    }
}
