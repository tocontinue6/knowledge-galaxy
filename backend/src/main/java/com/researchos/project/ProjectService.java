package com.researchos.project;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.researchos.audit.AuditService;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.PageResult;
import com.researchos.common.result.ResultCode;
import com.researchos.graph.projection.GraphProjectionEventPublisher;
import com.researchos.knowledge.KnowledgeItem;
import com.researchos.knowledge.mapper.KnowledgeItemMapper;
import com.researchos.model.ModelProfileService;
import com.researchos.project.dto.ProjectCreateRequest;
import com.researchos.project.dto.ProjectOverviewResponse;
import com.researchos.project.dto.ProjectResponse;
import com.researchos.project.dto.ProjectUpdateRequest;
import com.researchos.project.mapper.ProjectCascadeMapper;
import com.researchos.project.mapper.ProjectMapper;
import com.researchos.project.mapper.ProjectStatsMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 项目用例：CRUD、归档、级联软删除、概览统计。
 * 所有入口都先经过 ProjectAccessGuard。
 */
@Service
public class ProjectService {

    private static final Logger log = LoggerFactory.getLogger(ProjectService.class);
    private static final Set<String> ALLOWED_STATUS = Set.of("ACTIVE", "ARCHIVED");
    private static final int MAX_PAGE_SIZE = 100;

    private final ProjectMapper projectMapper;
    private final ProjectCascadeMapper cascadeMapper;
    private final ProjectStatsMapper statsMapper;
    private final ProjectAccessGuard accessGuard;
    private final AuditService auditService;
    private final ModelProfileService modelProfileService;
    private final KnowledgeItemMapper knowledgeItemMapper;
    private final GraphProjectionEventPublisher eventPublisher;

    public ProjectService(ProjectMapper projectMapper, ProjectCascadeMapper cascadeMapper,
                          ProjectStatsMapper statsMapper, ProjectAccessGuard accessGuard,
                          AuditService auditService, ModelProfileService modelProfileService,
                          KnowledgeItemMapper knowledgeItemMapper,
                          GraphProjectionEventPublisher eventPublisher) {
        this.projectMapper = projectMapper;
        this.cascadeMapper = cascadeMapper;
        this.statsMapper = statsMapper;
        this.accessGuard = accessGuard;
        this.auditService = auditService;
        this.modelProfileService = modelProfileService;
        this.knowledgeItemMapper = knowledgeItemMapper;
        this.eventPublisher = eventPublisher;
    }

    public PageResult<ProjectResponse> list(Long userId, String status, String keyword, int pageNum, int pageSize) {
        int safePageNum = Math.max(pageNum, 1);
        int safePageSize = Math.min(Math.max(pageSize, 1), MAX_PAGE_SIZE);

        LambdaQueryWrapper<Project> wrapper = new LambdaQueryWrapper<Project>()
                .eq(Project::getUserId, userId)
                .eq(Project::getDeleted, 0L)
                .eq(status != null && !status.isBlank(), Project::getStatus, status)
                .orderByDesc(Project::getUpdatedAt);
        if (keyword != null && !keyword.isBlank()) {
            String trimmed = keyword.trim();
            wrapper.and(w -> w.like(Project::getName, trimmed).or().like(Project::getResearchField, trimmed));
        }

        Page<Project> page = projectMapper.selectPage(new Page<>(safePageNum, safePageSize), wrapper);
        List<ProjectResponse> records = page.getRecords().stream().map(this::toResponse).toList();
        return new PageResult<>(records, page.getTotal(), safePageNum, safePageSize);
    }

    public ProjectResponse get(Long projectId, Long userId, String roleCode) {
        return toResponse(accessGuard.require(projectId, userId, roleCode));
    }

    public ProjectResponse create(Long userId, ProjectCreateRequest request) {
        Project project = new Project();
        project.setUserId(userId);
        project.setName(request.name().trim());
        project.setDescription(request.description());
        project.setResearchField(request.researchField());
        project.setStatus("ACTIVE");
        project.setStartDate(request.startDate());
        project.setEndDate(request.endDate());
        project.setCreatedBy(userId);
        project.setUpdatedBy(userId);
        projectMapper.insert(project);
        log.info("项目创建成功 projectId={} userId={}", project.getId(), userId);
        auditService.record(userId, "PROJECT_CREATE", "PROJECT", project.getId(),
                Map.of("name", project.getName()));
        // 插入后回读，拿到数据库默认值（version=0、createdAt/updatedAt）
        return toResponse(projectMapper.selectById(project.getId()));
    }

    public ProjectResponse update(Long projectId, Long userId, String roleCode, ProjectUpdateRequest request) {
        accessGuard.require(projectId, userId, roleCode);
        String status = request.status();
        if (status != null && !ALLOWED_STATUS.contains(status)) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "不支持的项目状态：" + status);
        }

        Project patch = new Project();
        patch.setId(projectId);
        patch.setName(request.name().trim());
        patch.setDescription(request.description());
        patch.setResearchField(request.researchField());
        patch.setStatus(status);
        patch.setStartDate(request.startDate());
        patch.setEndDate(request.endDate());
        patch.setUpdatedBy(userId);
        patch.setVersion(request.version());

        int affected = projectMapper.updateById(patch);
        if (affected == 0) {
            throw new BusinessException(ResultCode.VERSION_CONFLICT);
        }
        return toResponse(accessGuard.require(projectId, userId, roleCode));
    }

    @Transactional(rollbackFor = Exception.class)
    public ProjectResponse updateDefaultModel(Long projectId, Long userId, String roleCode,
                                              Long modelProfileId) {
        accessGuard.require(projectId, userId, roleCode);
        if (modelProfileId != null) {
            modelProfileService.requireUsable(userId, modelProfileId);
        }
        projectMapper.update(null, new LambdaUpdateWrapper<Project>()
                .eq(Project::getId, projectId)
                .eq(Project::getDeleted, 0L)
                .set(Project::getModelProfileId, modelProfileId)
                .set(Project::getUpdatedBy, userId));
        if (modelProfileId == null) {
            auditService.record(userId, "PROJECT_CLEAR_DEFAULT_MODEL", "PROJECT", projectId,
                    Map.of("defaultModel", false));
        } else {
            auditService.record(userId, "PROJECT_DEFAULT_MODEL", "PROJECT", projectId,
                    Map.of("modelProfileId", modelProfileId));
        }
        return toResponse(accessGuard.require(projectId, userId, roleCode));
    }

    @Transactional(rollbackFor = Exception.class)
    public void delete(Long projectId, Long userId, String roleCode) {
        accessGuard.require(projectId, userId, roleCode);

        List<Long> knowledgeIds = knowledgeItemMapper.selectList(new LambdaQueryWrapper<KnowledgeItem>()
                        .eq(KnowledgeItem::getProjectId, projectId)
                        .eq(KnowledgeItem::getDeleted, 0L))
                .stream().map(KnowledgeItem::getId).toList();

        cascadeMapper.softDeleteKnowledgeSources(projectId);
        cascadeMapper.softDeleteKnowledge(projectId);
        cascadeMapper.softDeleteFiles(projectId);
        cascadeMapper.softDeleteFolders(projectId);
        cascadeMapper.softDeletePaperLinks(projectId);
        cascadeMapper.softDeleteConversations(projectId);
        cascadeMapper.softDeleteTasks(projectId);

        projectMapper.update(null, new LambdaUpdateWrapper<Project>()
                .eq(Project::getId, projectId)
                .set(Project::getDeleted, projectId)
                .set(Project::getUpdatedBy, userId));
        GraphProjectionEventPublisher.Batch batch = eventPublisher.batch(projectId);
        knowledgeIds.forEach(batch::nodeDelete);
        batch.commit();
        log.info("项目已软删除 projectId={} userId={}", projectId, userId);
        auditService.record(userId, "PROJECT_DELETE", "PROJECT", projectId, Map.of("cascade", true));
    }

    public ProjectOverviewResponse overview(Long projectId, Long userId, String roleCode) {
        Project project = accessGuard.require(projectId, userId, roleCode);
        return new ProjectOverviewResponse(
                project.getId(),
                project.getName(),
                project.getStatus(),
                project.getResearchField(),
                project.getCreatedAt(),
                statsMapper.countFiles(projectId),
                statsMapper.countPapers(projectId),
                statsMapper.countKnowledge(projectId),
                statsMapper.countConversations(projectId),
                statsMapper.countPendingTasks(projectId));
    }

    private ProjectResponse toResponse(Project project) {
        return new ProjectResponse(project.getId(), project.getName(), project.getDescription(),
                project.getResearchField(), project.getModelProfileId(), project.getStatus(),
                project.getStartDate(), project.getEndDate(), project.getCreatedAt(),
                project.getUpdatedAt(), project.getVersion());
    }
}
