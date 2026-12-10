package com.researchos.share;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.researchos.audit.AuditService;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.PageResult;
import com.researchos.common.result.ResultCode;
import com.researchos.common.util.JsonUtils;
import com.researchos.graph.KnowledgeRelation;
import com.researchos.graph.dto.KnowledgeRelationCreateRequest;
import com.researchos.graph.mapper.KnowledgeRelationMapper;
import com.researchos.knowledge.KnowledgeItem;
import com.researchos.knowledge.mapper.KnowledgeItemMapper;
import com.researchos.notification.NotificationService;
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
import com.researchos.share.dto.ShareCreateRequest;
import com.researchos.share.dto.ShareResponse;
import com.researchos.share.dto.ShareUpdateRequest;
import com.researchos.share.dto.SharedGraphEdgeItem;
import com.researchos.share.dto.SharedGraphNodeItem;
import com.researchos.share.dto.SharedGraphResponse;
import com.researchos.share.dto.SharedNodeRequest;
import com.researchos.share.mapper.ShareRecordMapper;
import com.researchos.user.SysUser;
import com.researchos.user.mapper.SysUserMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 定向分享用例：把当前用户拥有的资源快照分享给指定用户。
 * 分享只复制资源摘要，接收方不会获得跨项目读取权限，因此这里不走 ProjectAccessGuard，
 * 而是直接用「项目归属或 created_by」判定资源是否属于发起人。
 */
@Service
public class ShareService {

    private static final int MAX_PAGE_SIZE = 100;
    private static final int SNAPSHOT_SUMMARY_LENGTH = 200;

    private static final String TYPE_KNOWLEDGE_GRAPH = "KNOWLEDGE_GRAPH";
    private static final String TYPE_IDEA = "IDEA";
    private static final String TYPE_DATASET = "DATASET";
    private static final String TYPE_MODEL = "MODEL";
    private static final String TYPE_EXPERIMENT = "EXPERIMENT";
    private static final String TYPE_ACHIEVEMENT = "ACHIEVEMENT";
    private static final String TYPE_PROJECT = "PROJECT";

    private static final Set<String> RESOURCE_TYPES = Set.of(TYPE_KNOWLEDGE_GRAPH, TYPE_IDEA, TYPE_DATASET,
            TYPE_MODEL, TYPE_EXPERIMENT, TYPE_ACHIEVEMENT, TYPE_PROJECT);
    private static final Map<String, String> RESOURCE_LABELS = Map.of(
            TYPE_KNOWLEDGE_GRAPH, "知识图谱",
            TYPE_IDEA, "科研想法",
            TYPE_DATASET, "数据集",
            TYPE_MODEL, "模型算法",
            TYPE_EXPERIMENT, "实验记录",
            TYPE_ACHIEVEMENT, "科研成果",
            TYPE_PROJECT, "科研项目");

    private static final String PERMISSION_VIEW = "VIEW";
    private static final String PERMISSION_EDIT = "EDIT";
    private static final Set<String> PERMISSIONS = Set.of(PERMISSION_VIEW, PERMISSION_EDIT);

    private static final String REVIEW_APPROVED = "APPROVED";
    /** 共享图谱可编辑的知识类型，与 KnowledgeService 保持一致 */
    private static final Set<String> KNOWLEDGE_TYPES = Set.of(
            "RESEARCH_PROBLEM", "BACKGROUND", "CONCEPT", "METHOD", "DATASET",
            "DATA_PROCESSING", "EXPERIMENT", "METRIC", "FINDING", "CONTRIBUTION",
            "LIMITATION", "DATA");
    private static final String DEFAULT_RELATION_TYPE = "RELATED";
    private static final int MAX_RELATION_TYPE_LENGTH = 32;
    private static final int MAX_LABEL_LENGTH = 255;
    private static final int MAX_DESCRIPTION_LENGTH = 1000;

    private final ShareRecordMapper shareRecordMapper;
    private final ProjectMapper projectMapper;
    private final KnowledgeItemMapper knowledgeItemMapper;
    private final KnowledgeRelationMapper relationMapper;
    private final ResearchIdeaMapper ideaMapper;
    private final ResearchDatasetMapper datasetMapper;
    private final ResearchModelMapper modelMapper;
    private final ResearchExperimentMapper experimentMapper;
    private final ResearchAchievementMapper achievementMapper;
    private final SysUserMapper userMapper;
    private final NotificationService notificationService;
    private final AuditService auditService;

    public ShareService(ShareRecordMapper shareRecordMapper, ProjectMapper projectMapper,
                        KnowledgeItemMapper knowledgeItemMapper, KnowledgeRelationMapper relationMapper,
                        ResearchIdeaMapper ideaMapper, ResearchDatasetMapper datasetMapper,
                        ResearchModelMapper modelMapper, ResearchExperimentMapper experimentMapper,
                        ResearchAchievementMapper achievementMapper, SysUserMapper userMapper,
                        NotificationService notificationService, AuditService auditService) {
        this.shareRecordMapper = shareRecordMapper;
        this.projectMapper = projectMapper;
        this.knowledgeItemMapper = knowledgeItemMapper;
        this.relationMapper = relationMapper;
        this.ideaMapper = ideaMapper;
        this.datasetMapper = datasetMapper;
        this.modelMapper = modelMapper;
        this.experimentMapper = experimentMapper;
        this.achievementMapper = achievementMapper;
        this.userMapper = userMapper;
        this.notificationService = notificationService;
        this.auditService = auditService;
    }

    // ------------------------------------------------------------------ 用例

    @Transactional(rollbackFor = Exception.class)
    public ShareResponse create(Long userId, ShareCreateRequest request) {
        String resourceType = normalizeResourceType(request.resourceType());
        if (Objects.equals(request.targetUserId(), userId)) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "不能分享给自己");
        }
        SysUser owner = requireUser(userId);
        requireUser(request.targetUserId());
        if (request.expiresAt() != null && request.expiresAt().isBefore(LocalDateTime.now())) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "有效期必须晚于当前时间");
        }
        ResourceRef resource = resolveResource(userId, resourceType, request.resourceId());

        ShareRecord row = new ShareRecord();
        row.setOwnerId(userId);
        row.setResourceType(resourceType);
        row.setResourceId(request.resourceId());
        row.setResourceTitle(resource.title());
        row.setTargetUserId(request.targetUserId());
        row.setPermission(normalizePermission(request.permission()));
        row.setSnapshot(resource.snapshotJson());
        row.setNote(request.note() == null || request.note().isBlank() ? null : request.note().trim());
        row.setExpiresAt(request.expiresAt());
        row.setRevoked(0);
        shareRecordMapper.insert(row);

        notificationService.notify(request.targetUserId(), NotificationService.TYPE_RESOURCE_SHARED,
                "收到一份定向分享",
                "「" + owner.getDisplayName() + "」向你分享了" + RESOURCE_LABELS.get(resourceType)
                        + "「" + resource.title() + "」。",
                NotificationService.BUSINESS_SHARE, row.getId());
        auditService.record(userId, "SHARE_CREATE", "SHARE", row.getId(),
                Map.of("resourceType", resourceType, "resourceId", request.resourceId()));
        return toResponses(List.of(shareRecordMapper.selectById(row.getId()))).get(0);
    }

    public PageResult<ShareResponse> mine(Long userId, int pageNum, int pageSize) {
        int safePageNum = Math.max(pageNum, 1);
        int safePageSize = Math.min(Math.max(pageSize, 1), MAX_PAGE_SIZE);
        Page<ShareRecord> page = shareRecordMapper.selectPage(new Page<>(safePageNum, safePageSize),
                new LambdaQueryWrapper<ShareRecord>()
                        .eq(ShareRecord::getOwnerId, userId)
                        .eq(ShareRecord::getDeleted, 0L)
                        .orderByDesc(ShareRecord::getId));
        return new PageResult<>(toResponses(page.getRecords()), page.getTotal(), safePageNum, safePageSize);
    }

    public PageResult<ShareResponse> received(Long userId, int pageNum, int pageSize) {
        int safePageNum = Math.max(pageNum, 1);
        int safePageSize = Math.min(Math.max(pageSize, 1), MAX_PAGE_SIZE);
        Page<ShareRecord> page = shareRecordMapper.selectPage(new Page<>(safePageNum, safePageSize),
                new LambdaQueryWrapper<ShareRecord>()
                        .eq(ShareRecord::getTargetUserId, userId)
                        .eq(ShareRecord::getRevoked, 0)
                        .eq(ShareRecord::getDeleted, 0L)
                        .orderByDesc(ShareRecord::getId));
        return new PageResult<>(toResponses(page.getRecords()), page.getTotal(), safePageNum, safePageSize);
    }

    @Transactional(rollbackFor = Exception.class)
    public void revoke(Long shareId, Long userId) {
        ShareRecord row = shareRecordMapper.selectById(shareId);
        if (row == null || (row.getDeleted() != null && row.getDeleted() != 0L)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "分享不存在或已撤销");
        }
        if (!Objects.equals(row.getOwnerId(), userId)) {
            throw new BusinessException(ResultCode.FORBIDDEN, "只有分享发起人可撤销");
        }
        ShareRecord patch = new ShareRecord();
        patch.setId(shareId);
        patch.setRevoked(1);
        patch.setDeleted(shareId);
        shareRecordMapper.updateById(patch);
        auditService.record(userId, "SHARE_REVOKE", "SHARE", shareId, Map.of());
    }

    /**
     * 调整分享权限与有效期：仅发起人可操作；expiresAt 为空表示长期有效。
     */
    @Transactional(rollbackFor = Exception.class)
    public ShareResponse update(Long shareId, Long userId, ShareUpdateRequest request) {
        ShareRecord row = shareRecordMapper.selectById(shareId);
        if (row == null || isDeleted(row.getDeleted())) {
            throw new BusinessException(ResultCode.NOT_FOUND, "分享不存在或已撤销");
        }
        if (!Objects.equals(row.getOwnerId(), userId)) {
            throw new BusinessException(ResultCode.FORBIDDEN, "只有分享发起人可调整权限");
        }
        if (request == null) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "请提供需要调整的权限或有效期");
        }
        if (request.expiresAt() != null && request.expiresAt().isBefore(LocalDateTime.now())) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "有效期必须晚于当前时间");
        }
        LambdaUpdateWrapper<ShareRecord> wrapper = new LambdaUpdateWrapper<ShareRecord>()
                .eq(ShareRecord::getId, shareId);
        if (request.permission() != null && !request.permission().isBlank()) {
            wrapper.set(ShareRecord::getPermission, normalizePermission(request.permission()));
        }
        // 显式 set 允许把有效期清回"长期有效"
        wrapper.set(ShareRecord::getExpiresAt, request.expiresAt());
        shareRecordMapper.update(null, wrapper);

        auditService.record(userId, "SHARE_UPDATE", "SHARE", shareId,
                map("permission", request.permission(), "expiresAt", request.expiresAt()));
        return toResponses(List.of(shareRecordMapper.selectById(shareId))).get(0);
    }

    /** 接收方打开共享知识图谱：VIEW 只读，EDIT 可编辑 */
    public SharedGraphResponse sharedGraph(Long shareId, Long userId) {
        ShareContext context = requireGraphShare(shareId, userId, false);
        List<KnowledgeItem> items = knowledgeItemMapper.selectList(new LambdaQueryWrapper<KnowledgeItem>()
                .eq(KnowledgeItem::getProjectId, context.project().getId())
                .eq(KnowledgeItem::getReviewStatus, REVIEW_APPROVED)
                .eq(KnowledgeItem::getDeleted, 0L)
                .orderByAsc(KnowledgeItem::getId));
        List<KnowledgeRelation> relations = relationMapper.selectList(
                new LambdaQueryWrapper<KnowledgeRelation>()
                        .eq(KnowledgeRelation::getProjectId, context.project().getId())
                        .eq(KnowledgeRelation::getReviewStatus, REVIEW_APPROVED)
                        .eq(KnowledgeRelation::getDeleted, 0L)
                        .orderByAsc(KnowledgeRelation::getId));
        List<SharedGraphNodeItem> nodes = items.stream()
                .map(item -> new SharedGraphNodeItem(item.getId(), item.getTitle(), item.getContent(),
                        item.getKnowledgeType(), item.getReviewStatus()))
                .toList();
        Set<Long> nodeIds = new java.util.HashSet<>();
        nodes.forEach(node -> nodeIds.add(node.id()));
        List<SharedGraphEdgeItem> edges = relations.stream()
                .filter(relation -> nodeIds.contains(relation.getSourceKnowledgeId())
                        && nodeIds.contains(relation.getTargetKnowledgeId()))
                .map(relation -> new SharedGraphEdgeItem(relation.getId(),
                        relation.getSourceKnowledgeId(), relation.getTargetKnowledgeId(),
                        relation.getRelationType(), relation.getLabel()))
                .toList();
        boolean editable = PERMISSION_EDIT.equals(context.share().getPermission());
        return new SharedGraphResponse(shareId, context.project().getId(),
                context.project().getName(), context.share().getPermission(), editable, nodes, edges);
    }

    @Transactional(rollbackFor = Exception.class)
    public SharedGraphResponse createNode(Long shareId, Long userId, SharedNodeRequest request) {
        ShareContext context = requireGraphShare(shareId, userId, true);
        KnowledgeItem item = new KnowledgeItem();
        item.setProjectId(context.project().getId());
        item.setTitle(request.title().trim());
        item.setContent(request.content().trim());
        item.setKnowledgeType(normalizeKnowledgeType(request.knowledgeType()));
        // 分享编辑由用户直接操作，直接进入正式图谱，避免新增节点不可见
        item.setSourceType("SHARED_EDIT");
        item.setReviewStatus(REVIEW_APPROVED);
        item.setCreatedBy(userId);
        item.setUpdatedBy(userId);
        knowledgeItemMapper.insert(item);
        refreshSnapshot(context.share());
        auditService.record(userId, "SHARED_GRAPH_NODE_CREATE", "SHARE", shareId,
                map("nodeId", item.getId(), "projectId", context.project().getId()));
        return sharedGraph(shareId, userId);
    }

    @Transactional(rollbackFor = Exception.class)
    public SharedGraphResponse updateNode(Long shareId, Long userId, Long nodeId,
                                          SharedNodeRequest request) {
        ShareContext context = requireGraphShare(shareId, userId, true);
        requireSharedNode(context, nodeId);
        KnowledgeItem patch = new KnowledgeItem();
        patch.setId(nodeId);
        patch.setTitle(request.title().trim());
        patch.setContent(request.content().trim());
        patch.setKnowledgeType(normalizeKnowledgeType(request.knowledgeType()));
        patch.setUpdatedBy(userId);
        knowledgeItemMapper.updateById(patch);
        refreshSnapshot(context.share());
        auditService.record(userId, "SHARED_GRAPH_NODE_UPDATE", "SHARE", shareId,
                map("nodeId", nodeId));
        return sharedGraph(shareId, userId);
    }

    @Transactional(rollbackFor = Exception.class)
    public SharedGraphResponse deleteNode(Long shareId, Long userId, Long nodeId) {
        ShareContext context = requireGraphShare(shareId, userId, true);
        requireSharedNode(context, nodeId);
        KnowledgeItem patch = new KnowledgeItem();
        patch.setId(nodeId);
        patch.setDeleted(nodeId);
        patch.setUpdatedBy(userId);
        knowledgeItemMapper.updateById(patch);
        // 同步软删除关联边，避免图谱中出现悬空关系
        relationMapper.update(null, new LambdaUpdateWrapper<KnowledgeRelation>()
                .eq(KnowledgeRelation::getProjectId, context.project().getId())
                .eq(KnowledgeRelation::getDeleted, 0L)
                .and(wrapper -> wrapper.eq(KnowledgeRelation::getSourceKnowledgeId, nodeId)
                        .or().eq(KnowledgeRelation::getTargetKnowledgeId, nodeId))
                .set(KnowledgeRelation::getDeleted, nodeId));
        refreshSnapshot(context.share());
        auditService.record(userId, "SHARED_GRAPH_NODE_DELETE", "SHARE", shareId,
                map("nodeId", nodeId));
        return sharedGraph(shareId, userId);
    }

    @Transactional(rollbackFor = Exception.class)
    public SharedGraphResponse createRelation(Long shareId, Long userId,
                                              KnowledgeRelationCreateRequest request) {
        ShareContext context = requireGraphShare(shareId, userId, true);
        if (Objects.equals(request.sourceKnowledgeId(), request.targetKnowledgeId())) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "起始与目标知识不能相同");
        }
        requireSharedNode(context, request.sourceKnowledgeId());
        requireSharedNode(context, request.targetKnowledgeId());
        KnowledgeRelation relation = new KnowledgeRelation();
        relation.setProjectId(context.project().getId());
        relation.setSourceKnowledgeId(request.sourceKnowledgeId());
        relation.setTargetKnowledgeId(request.targetKnowledgeId());
        relation.setRelationType(trimOr(request.relationType(), DEFAULT_RELATION_TYPE,
                MAX_RELATION_TYPE_LENGTH));
        relation.setLabel(truncate(request.label(), MAX_LABEL_LENGTH));
        relation.setDescription(truncate(request.description(), MAX_DESCRIPTION_LENGTH));
        relation.setSourceType("SHARED_EDIT");
        relation.setReviewStatus(REVIEW_APPROVED);
        relation.setCreatedBy(userId);
        relation.setUpdatedBy(userId);
        relationMapper.insert(relation);
        refreshSnapshot(context.share());
        auditService.record(userId, "SHARED_GRAPH_RELATION_CREATE", "SHARE", shareId,
                map("relationId", relation.getId()));
        return sharedGraph(shareId, userId);
    }

    @Transactional(rollbackFor = Exception.class)
    public SharedGraphResponse deleteRelation(Long shareId, Long userId, Long relationId) {
        ShareContext context = requireGraphShare(shareId, userId, true);
        KnowledgeRelation relation = relationMapper.selectById(relationId);
        if (relation == null || isDeleted(relation.getDeleted())
                || !context.project().getId().equals(relation.getProjectId())) {
            throw new BusinessException(ResultCode.NOT_FOUND, "关系不存在或不属于该分享图谱");
        }
        KnowledgeRelation patch = new KnowledgeRelation();
        patch.setId(relationId);
        patch.setDeleted(relationId);
        patch.setUpdatedBy(userId);
        relationMapper.updateById(patch);
        refreshSnapshot(context.share());
        auditService.record(userId, "SHARED_GRAPH_RELATION_DELETE", "SHARE", shareId,
                map("relationId", relationId));
        return sharedGraph(shareId, userId);
    }

    // -------------------------------------------------------------- 资源解析

    private ResourceRef resolveResource(Long userId, String resourceType, Long resourceId) {
        return switch (resourceType) {
            case TYPE_KNOWLEDGE_GRAPH -> knowledgeGraphSnapshot(userId, resourceId);
            case TYPE_IDEA -> ideaSnapshot(userId, resourceId);
            case TYPE_DATASET -> datasetSnapshot(userId, resourceId);
            case TYPE_MODEL -> modelSnapshot(userId, resourceId);
            case TYPE_EXPERIMENT -> experimentSnapshot(userId, resourceId);
            case TYPE_ACHIEVEMENT -> achievementSnapshot(userId, resourceId);
            case TYPE_PROJECT -> projectSnapshot(userId, resourceId);
            default -> throw new BusinessException(ResultCode.PARAM_INVALID, "不支持的资源类型：" + resourceType);
        };
    }

    /** 知识图谱分享 resourceId 即项目 ID，只取已审核知识节点与已确认关系 */
    private ResourceRef knowledgeGraphSnapshot(Long userId, Long projectId) {
        return buildGraphSnapshot(requireOwnedProject(userId, projectId));
    }

    /** 生成图谱快照：分享创建与共享编辑后刷新都复用同一份逻辑 */
    private ResourceRef buildGraphSnapshot(Project project) {
        List<KnowledgeItem> items = knowledgeItemMapper.selectList(new LambdaQueryWrapper<KnowledgeItem>()
                .eq(KnowledgeItem::getProjectId, project.getId())
                .eq(KnowledgeItem::getReviewStatus, REVIEW_APPROVED)
                .eq(KnowledgeItem::getDeleted, 0L)
                .orderByAsc(KnowledgeItem::getId));
        List<KnowledgeRelation> relations = relationMapper.selectList(
                new LambdaQueryWrapper<KnowledgeRelation>()
                        .eq(KnowledgeRelation::getProjectId, project.getId())
                        .eq(KnowledgeRelation::getReviewStatus, REVIEW_APPROVED)
                        .eq(KnowledgeRelation::getDeleted, 0L)
                        .orderByAsc(KnowledgeRelation::getId));
        List<Map<String, Object>> nodes = new ArrayList<>();
        for (KnowledgeItem item : items) {
            nodes.add(map("id", item.getId(), "title", item.getTitle(),
                    "knowledgeType", item.getKnowledgeType(), "reviewStatus", item.getReviewStatus()));
        }
        List<Map<String, Object>> edges = new ArrayList<>();
        for (KnowledgeRelation relation : relations) {
            edges.add(map("sourceId", relation.getSourceKnowledgeId(),
                    "targetId", relation.getTargetKnowledgeId(),
                    "relationType", relation.getRelationType(), "label", relation.getLabel()));
        }
        String snapshot = JsonUtils.toJson(map("nodes", nodes, "edges", edges));
        return new ResourceRef(project.getName() + " · 知识图谱", snapshot);
    }

    private ResourceRef ideaSnapshot(Long userId, Long resourceId) {
        ResearchIdea idea = ideaMapper.selectById(resourceId);
        if (idea == null || isDeleted(idea.getDeleted())) {
            throw new BusinessException(ResultCode.NOT_FOUND, "科研想法不存在或已删除");
        }
        requireOwnership(userId, idea.getProjectId(), idea.getCreatedBy());
        return assetSnapshot(idea.getTitle(), idea.getContent(), idea.getProjectId(), idea.getUpdatedAt());
    }

    private ResourceRef datasetSnapshot(Long userId, Long resourceId) {
        ResearchDataset dataset = datasetMapper.selectById(resourceId);
        if (dataset == null || isDeleted(dataset.getDeleted())) {
            throw new BusinessException(ResultCode.NOT_FOUND, "数据集不存在或已删除");
        }
        requireOwnership(userId, dataset.getProjectId(), dataset.getCreatedBy());
        return assetSnapshot(dataset.getName(), dataset.getDescription(), dataset.getProjectId(),
                dataset.getUpdatedAt());
    }

    private ResourceRef modelSnapshot(Long userId, Long resourceId) {
        ResearchModel model = modelMapper.selectById(resourceId);
        if (model == null || isDeleted(model.getDeleted())) {
            throw new BusinessException(ResultCode.NOT_FOUND, "模型不存在或已删除");
        }
        requireOwnership(userId, model.getProjectId(), model.getCreatedBy());
        return assetSnapshot(model.getName(), model.getPrinciple(), model.getProjectId(),
                model.getUpdatedAt());
    }

    private ResourceRef experimentSnapshot(Long userId, Long resourceId) {
        ResearchExperiment experiment = experimentMapper.selectById(resourceId);
        if (experiment == null || isDeleted(experiment.getDeleted())) {
            throw new BusinessException(ResultCode.NOT_FOUND, "实验记录不存在或已删除");
        }
        requireOwnership(userId, experiment.getProjectId(), experiment.getCreatedBy());
        return assetSnapshot(experiment.getName(), experiment.getObjective(), experiment.getProjectId(),
                experiment.getUpdatedAt());
    }

    private ResourceRef achievementSnapshot(Long userId, Long resourceId) {
        ResearchAchievement achievement = achievementMapper.selectById(resourceId);
        if (achievement == null || isDeleted(achievement.getDeleted())) {
            throw new BusinessException(ResultCode.NOT_FOUND, "科研成果不存在或已删除");
        }
        requireOwnership(userId, achievement.getProjectId(), achievement.getCreatedBy());
        return assetSnapshot(achievement.getTitle(), achievement.getDescription(),
                achievement.getProjectId(), achievement.getUpdatedAt());
    }

    private ResourceRef projectSnapshot(Long userId, Long projectId) {
        Project project = requireOwnedProject(userId, projectId);
        return assetSnapshot(project.getName(), project.getDescription(), project.getId(),
                project.getUpdatedAt());
    }

    /** 非图谱资源只暴露摘要、项目 ID 与更新时间，不复制明细字段 */
    private ResourceRef assetSnapshot(String title, String summarySource, Long projectId,
                                      LocalDateTime updatedAt) {
        String snapshot = JsonUtils.toJson(map("summary", summarize(summarySource),
                "projectId", projectId,
                "updatedAt", updatedAt == null ? null : updatedAt.toString()));
        return new ResourceRef(title, snapshot);
    }

    // -------------------------------------------------------------- 内部方法

    private Project requireOwnedProject(Long userId, Long projectId) {
        Project project = projectMapper.selectById(projectId);
        if (project == null || isDeleted(project.getDeleted())) {
            throw new BusinessException(ResultCode.NOT_FOUND, "项目不存在或已删除");
        }
        if (!Objects.equals(project.getUserId(), userId)) {
            throw new BusinessException(ResultCode.FORBIDDEN, "只能分享属于你的资源");
        }
        return project;
    }

    /** 资源归属：项目属于当前用户，或该资源的 created_by 是当前用户 */
    private void requireOwnership(Long userId, Long projectId, Long createdBy) {
        if (Objects.equals(createdBy, userId)) {
            return;
        }
        Project project = projectId == null ? null : projectMapper.selectById(projectId);
        boolean owned = project != null && !isDeleted(project.getDeleted())
                && Objects.equals(project.getUserId(), userId);
        if (!owned) {
            throw new BusinessException(ResultCode.FORBIDDEN, "只能分享属于你的资源");
        }
    }

    /** 共享图谱访问校验：必须是接收人、未撤销、未过期，且资源为知识图谱 */
    private ShareContext requireGraphShare(Long shareId, Long userId, boolean requireEdit) {
        ShareRecord row = shareRecordMapper.selectById(shareId);
        if (row == null || isDeleted(row.getDeleted())
                || (row.getRevoked() != null && row.getRevoked() == 1)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "分享不存在或已撤销");
        }
        if (!Objects.equals(row.getTargetUserId(), userId)) {
            throw new BusinessException(ResultCode.FORBIDDEN, "无权访问该分享");
        }
        if (row.getExpiresAt() != null && row.getExpiresAt().isBefore(LocalDateTime.now())) {
            throw new BusinessException(ResultCode.STATE_CONFLICT, "分享已过期");
        }
        if (!TYPE_KNOWLEDGE_GRAPH.equals(row.getResourceType())) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "仅知识图谱分享支持该操作");
        }
        Project project = projectMapper.selectById(row.getResourceId());
        if (project == null || isDeleted(project.getDeleted())) {
            throw new BusinessException(ResultCode.NOT_FOUND, "分享的项目已不存在");
        }
        if (requireEdit && !PERMISSION_EDIT.equals(row.getPermission())) {
            throw new BusinessException(ResultCode.FORBIDDEN, "该分享为只读权限，无法编辑知识图谱");
        }
        return new ShareContext(row, project);
    }

    private KnowledgeItem requireSharedNode(ShareContext context, Long nodeId) {
        if (nodeId == null) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "缺少知识节点 ID");
        }
        KnowledgeItem item = knowledgeItemMapper.selectById(nodeId);
        if (item == null || isDeleted(item.getDeleted())
                || !context.project().getId().equals(item.getProjectId())) {
            throw new BusinessException(ResultCode.NOT_FOUND, "知识节点不存在或不属于该分享图谱");
        }
        return item;
    }

    /** 共享编辑后刷新分享快照，保证"分享给我的"卡片预览与图谱一致 */
    private void refreshSnapshot(ShareRecord share) {
        Project project = projectMapper.selectById(share.getResourceId());
        if (project == null || isDeleted(project.getDeleted())) {
            return;
        }
        ResourceRef ref = buildGraphSnapshot(project);
        ShareRecord patch = new ShareRecord();
        patch.setId(share.getId());
        patch.setResourceTitle(ref.title());
        patch.setSnapshot(ref.snapshotJson());
        shareRecordMapper.updateById(patch);
    }

    private String normalizeKnowledgeType(String type) {
        if (type == null || type.isBlank()) {
            return "FINDING";
        }
        String upper = type.trim().toUpperCase();
        if (!KNOWLEDGE_TYPES.contains(upper)) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "不支持的知识类型：" + type);
        }
        return upper;
    }

    private String trimOr(String value, String fallback, int maxLength) {
        if (value == null || value.isBlank()) {
            return fallback;
        }
        return truncate(value.trim(), maxLength);
    }

    private String truncate(String value, int maxLength) {
        if (value == null) {
            return null;
        }
        return value.length() > maxLength ? value.substring(0, maxLength) : value;
    }

    private SysUser requireUser(Long userId) {
        SysUser user = userMapper.selectById(userId);
        if (user == null || isDeleted(user.getDeleted())) {
            throw new BusinessException(ResultCode.NOT_FOUND, "用户不存在");
        }
        return user;
    }

    private boolean isDeleted(Long deleted) {
        return deleted != null && deleted != 0L;
    }

    private String normalizeResourceType(String resourceType) {
        String upper = resourceType == null ? "" : resourceType.trim().toUpperCase();
        if (!RESOURCE_TYPES.contains(upper)) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "不支持的资源类型：" + resourceType);
        }
        return upper;
    }

    private String normalizePermission(String permission) {
        if (permission == null || permission.isBlank()) {
            return PERMISSION_VIEW;
        }
        String upper = permission.trim().toUpperCase();
        if (!PERMISSIONS.contains(upper)) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "不支持的权限：" + permission);
        }
        return upper;
    }

    private String summarize(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String trimmed = text.trim();
        return trimmed.length() > SNAPSHOT_SUMMARY_LENGTH
                ? trimmed.substring(0, SNAPSHOT_SUMMARY_LENGTH) + "…" : trimmed;
    }

    private List<ShareResponse> toResponses(List<ShareRecord> rows) {
        if (rows.isEmpty()) {
            return List.of();
        }
        List<Long> userIds = new ArrayList<>();
        rows.forEach(row -> {
            userIds.add(row.getOwnerId());
            userIds.add(row.getTargetUserId());
        });
        Map<Long, String> names = userNames(userIds);
        LocalDateTime now = LocalDateTime.now();
        return rows.stream()
                .map(row -> new ShareResponse(row.getId(), row.getOwnerId(),
                        names.getOrDefault(row.getOwnerId(), "未知用户"), row.getResourceType(),
                        row.getResourceId(), row.getResourceTitle(), row.getTargetUserId(),
                        names.getOrDefault(row.getTargetUserId(), "未知用户"), row.getPermission(),
                        row.getNote(), JsonUtils.fromJson(row.getSnapshot(), Map.class),
                        row.getExpiresAt(),
                        row.getExpiresAt() != null && row.getExpiresAt().isBefore(now),
                        row.getRevoked() != null && row.getRevoked() == 1, row.getCreatedAt()))
                .toList();
    }

    private Map<Long, String> userNames(Collection<Long> userIds) {
        List<Long> ids = userIds.stream().filter(Objects::nonNull).distinct().toList();
        if (ids.isEmpty()) {
            return Map.of();
        }
        Map<Long, String> names = new HashMap<>();
        userMapper.selectList(new LambdaQueryWrapper<SysUser>()
                        .in(SysUser::getId, ids)
                        .eq(SysUser::getDeleted, 0L))
                .forEach(user -> names.put(user.getId(), user.getDisplayName()));
        return names;
    }

    /** 顺序保留的弱类型 Map，便于 JsonUtils 直接序列化为快照 */
    private Map<String, Object> map(Object... pairs) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (int index = 0; index + 1 < pairs.length; index += 2) {
            result.put(String.valueOf(pairs[index]), pairs[index + 1]);
        }
        return result;
    }

    private record ResourceRef(String title, String snapshotJson) {
    }

    private record ShareContext(ShareRecord share, Project project) {
    }
}
