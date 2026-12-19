package com.researchos.graph;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.researchos.audit.AuditService;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.common.util.JsonUtils;
import com.researchos.graph.dto.GraphEdgeResponse;
import com.researchos.graph.dto.GraphImportRequest;
import com.researchos.graph.dto.GraphImportResponse;
import com.researchos.graph.dto.GraphNodeResponse;
import com.researchos.graph.dto.GraphQuery;
import com.researchos.graph.dto.GraphStatsResponse;
import com.researchos.graph.dto.ImportEdge;
import com.researchos.graph.dto.ImportNode;
import com.researchos.graph.dto.KnowledgeGraphResponse;
import com.researchos.graph.dto.KnowledgeRelationCreateRequest;
import com.researchos.graph.dto.KnowledgeRelationDetailResponse;
import com.researchos.graph.dto.KnowledgeRelationResponse;
import com.researchos.graph.dto.KnowledgeRelationUpdateRequest;
import com.researchos.graph.dto.RelationSuggestResponse;
import com.researchos.graph.mapper.KnowledgeRelationMapper;
import com.researchos.graph.projection.GraphProjectionEventPublisher;
import com.researchos.knowledge.KnowledgeItem;
import com.researchos.knowledge.KnowledgeSource;
import com.researchos.knowledge.KnowledgeTypes;
import com.researchos.knowledge.dto.BatchReviewRequest;
import com.researchos.knowledge.dto.BatchReviewResponse;
import com.researchos.knowledge.dto.KnowledgeSourceResponse;
import com.researchos.knowledge.mapper.KnowledgeItemMapper;
import com.researchos.knowledge.mapper.KnowledgeSourceMapper;
import com.researchos.literature.ProjectPaper;
import com.researchos.literature.mapper.ProjectPaperMapper;
import com.researchos.model.ModelClient;
import com.researchos.model.PromptTemplates;
import com.researchos.project.ProjectAccessGuard;
import com.researchos.quota.QuotaService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 知识图谱用例：节点取知识条目，边取知识关系。
 * AI 推荐的关系一律 PENDING，用户确认后才进入正式图谱；人工创建的关系直接 APPROVED。
 */
@Service
public class KnowledgeGraphService {

    private static final Logger log = LoggerFactory.getLogger(KnowledgeGraphService.class);
    private static final int SUGGEST_KNOWLEDGE_LIMIT = 40;
    private static final int SUGGEST_MAX_RELATIONS = 8;
    private static final int CONTENT_PREVIEW = 160;
    /** 单次图谱查询默认返回节点上限，超出时通过 truncated 标记 */
    private static final int DEFAULT_GRAPH_LIMIT = 500;
    private static final int MAX_GRAPH_LIMIT = 2000;
    private static final Set<String> REVIEW_STATUSES = Set.of("PENDING", "APPROVED", "REJECTED");

    private final KnowledgeItemMapper itemMapper;
    private final KnowledgeSourceMapper sourceMapper;
    private final KnowledgeRelationMapper relationMapper;
    private final ProjectPaperMapper projectPaperMapper;
    private final KnowledgeGraphVersionService versionService;
    private final KnowledgeRelationEvidenceService evidenceService;
    private final GraphViewStatsService statsService;
    private final ProjectAccessGuard accessGuard;
    private final ModelClient modelClient;
    private final PromptTemplates promptTemplates;
    private final AuditService auditService;
    private final QuotaService quotaService;
    private final GraphProjectionEventPublisher eventPublisher;

    public KnowledgeGraphService(KnowledgeItemMapper itemMapper, KnowledgeSourceMapper sourceMapper,
                                 KnowledgeRelationMapper relationMapper, ProjectPaperMapper projectPaperMapper,
                                 KnowledgeGraphVersionService versionService,
                                 KnowledgeRelationEvidenceService evidenceService,
                                 GraphViewStatsService statsService,
                                 ProjectAccessGuard accessGuard, ModelClient modelClient,
                                 PromptTemplates promptTemplates, AuditService auditService,
                                 QuotaService quotaService,
                                 GraphProjectionEventPublisher eventPublisher) {
        this.itemMapper = itemMapper;
        this.sourceMapper = sourceMapper;
        this.relationMapper = relationMapper;
        this.projectPaperMapper = projectPaperMapper;
        this.versionService = versionService;
        this.evidenceService = evidenceService;
        this.statsService = statsService;
        this.accessGuard = accessGuard;
        this.modelClient = modelClient;
        this.promptTemplates = promptTemplates;
        this.auditService = auditService;
        this.quotaService = quotaService;
        this.eventPublisher = eventPublisher;
    }

    /**
     * 多图谱数据查询：按视图的类型注册表筛选节点与关系，支持关键词、论文、
     * 实体类型、关系类型、审核状态筛选，以及指定节点的局部子图。
     * 默认只返回 APPROVED 的边；includePendingRelations=true 时一并返回待审核边。
     */
    public KnowledgeGraphResponse graph(Long projectId, Long userId, String roleCode, GraphQuery query) {
        accessGuard.require(projectId, userId, roleCode);
        GraphViewType view = resolveView(query.view());
        String keyword = blankToNull(query.keyword());
        String knowledgeTypeFilter = normalizeKnowledgeTypeFilter(query.knowledgeType());
        String relationTypeFilter = normalizeRelationTypeFilter(query.relationType());
        String reviewStatusFilter = normalizeReviewStatusFilter(query.reviewStatus());
        int depth = query.depth() == null ? 1 : Math.min(Math.max(query.depth(), 1), 2);
        int limit = query.limit() == null ? DEFAULT_GRAPH_LIMIT
                : Math.min(Math.max(query.limit(), 1), MAX_GRAPH_LIMIT);

        List<KnowledgeItem> allItems = listProjectKnowledge(projectId);
        List<KnowledgeRelation> allRelations = relationMapper.selectList(
                new LambdaQueryWrapper<KnowledgeRelation>()
                        .eq(KnowledgeRelation::getProjectId, projectId)
                        .eq(KnowledgeRelation::getDeleted, 0L)
                        .orderByAsc(KnowledgeRelation::getId));

        Set<String> viewTypes = GraphViewCatalog.knowledgeTypes(view);
        Set<String> viewRelationTypes = GraphViewCatalog.relationTypes(view);
        List<KnowledgeItem> items = allItems.stream()
                .filter(item -> viewTypes.contains(item.getKnowledgeType()))
                .filter(item -> knowledgeTypeFilter == null
                        || knowledgeTypeFilter.equals(item.getKnowledgeType()))
                .filter(item -> reviewStatusFilter == null
                        || reviewStatusFilter.equals(item.getReviewStatus()))
                .filter(item -> matchesKeyword(item, keyword))
                .toList();
        if (query.paperId() != null) {
            Set<Long> paperKnowledgeIds = knowledgeIdsOfPaper(query.paperId());
            items = items.stream().filter(item -> paperKnowledgeIds.contains(item.getId())).toList();
        }

        Set<Long> visibleNodeIds = idsOf(items);
        List<KnowledgeRelation> relations = allRelations.stream()
                .filter(relation -> query.includePendingRelations()
                        // 审核视图只额外包含待审核边，已驳回边不得再出现在图谱中
                        ? !"REJECTED".equals(relation.getReviewStatus())
                        : "APPROVED".equals(relation.getReviewStatus()))
                .filter(relation -> viewRelationTypes.contains(relation.getRelationType()))
                .filter(relation -> relationTypeFilter == null
                        || relationTypeFilter.equals(relation.getRelationType()))
                .filter(relation -> visibleNodeIds.contains(relation.getSourceKnowledgeId())
                        && visibleNodeIds.contains(relation.getTargetKnowledgeId()))
                .toList();
        if (query.paperId() != null) {
            Set<Long> paperRelationIds = relationIdsOfPaper(query.paperId());
            relations = relations.stream()
                    .filter(relation -> query.paperId().equals(relation.getPaperId())
                            || paperRelationIds.contains(relation.getId()))
                    .toList();
        }

        // 指定关系类型时只保留该类型关系的两端节点，避免返回大量无关孤立节点
        if (relationTypeFilter != null) {
            Set<Long> relationNodeIds = new HashSet<>();
            for (KnowledgeRelation relation : relations) {
                relationNodeIds.add(relation.getSourceKnowledgeId());
                relationNodeIds.add(relation.getTargetKnowledgeId());
            }
            items = items.stream().filter(item -> relationNodeIds.contains(item.getId())).toList();
        }
        Set<Long> currentNodeIds = idsOf(items);

        // 指定节点时只返回其 1-2 跳局部子图，避免大图谱全量加载
        if (query.nodeId() != null) {
            if (!currentNodeIds.contains(query.nodeId())) {
                items = List.of();
                relations = List.of();
            } else {
                Set<Long> reachable = reachableNodeIds(query.nodeId(), depth, relations);
                items = items.stream().filter(item -> reachable.contains(item.getId())).toList();
                Set<Long> reachableIds = idsOf(items);
                relations = relations.stream()
                        .filter(relation -> reachableIds.contains(relation.getSourceKnowledgeId())
                                && reachableIds.contains(relation.getTargetKnowledgeId()))
                        .toList();
            }
        }

        boolean truncated = items.size() > limit;
        if (truncated) {
            items = items.subList(0, limit);
        }
        Set<Long> finalNodeIds = idsOf(items);
        relations = relations.stream()
                .filter(relation -> finalNodeIds.contains(relation.getSourceKnowledgeId())
                        && finalNodeIds.contains(relation.getTargetKnowledgeId()))
                .toList();
        Map<Long, KnowledgeItem> itemMap = new LinkedHashMap<>();
        items.forEach(item -> itemMap.put(item.getId(), item));

        Map<Long, Integer> sourceCounts = countSources(itemMap.keySet());
        KnowledgeGraphVersionService.PublishedMembership published =
                versionService.publishedMembership(projectId);
        Set<Long> publishedNodeIds = published == null ? Set.of() : published.nodeIds();
        Set<String> publishedEdgeKeys = published == null ? Set.of() : published.edgeKeys();

        List<GraphEdgeResponse> edges = new ArrayList<>();
        Map<Long, Integer> degrees = new HashMap<>();
        for (KnowledgeRelation relation : relations) {
            if (!itemMap.containsKey(relation.getSourceKnowledgeId())
                    || !itemMap.containsKey(relation.getTargetKnowledgeId())) {
                continue;
            }
            edges.add(new GraphEdgeResponse(relation.getId(), relation.getSourceKnowledgeId(),
                    relation.getTargetKnowledgeId(), relation.getRelationType(), relation.getLabel(),
                    relation.getSourceType(), relation.getReviewStatus(), relation.getConfidence(),
                    relation.getDescription(), relation.getPaperId(), relation.getEvidenceText(),
                    relation.getEvidencePage(), relation.getEvidenceChunkId(), relation.getJudgmentType(),
                    publishedEdgeKeys.contains(KnowledgeGraphVersionService.edgeKey(
                            relation.getSourceKnowledgeId(), relation.getTargetKnowledgeId(),
                            relation.getRelationType()))));
            degrees.merge(relation.getSourceKnowledgeId(), 1, Integer::sum);
            degrees.merge(relation.getTargetKnowledgeId(), 1, Integer::sum);
        }

        List<GraphNodeResponse> nodes = items.stream()
                .map(item -> new GraphNodeResponse(item.getId(), item.getTitle(), item.getKnowledgeType(),
                        item.getReviewStatus(), item.getConfidence(),
                        sourceCounts.getOrDefault(item.getId(), 0), degrees.getOrDefault(item.getId(), 0),
                        publishedNodeIds.contains(item.getId())))
                .toList();

        long approvedNodes = allItems.stream()
                .filter(item -> "APPROVED".equals(item.getReviewStatus())).count();
        Set<Long> allItemIds = idsOf(allItems);
        long approvedEdges = allRelations.stream()
                .filter(relation -> "APPROVED".equals(relation.getReviewStatus()))
                .filter(relation -> allItemIds.contains(relation.getSourceKnowledgeId())
                        && allItemIds.contains(relation.getTargetKnowledgeId()))
                .count();
        long pendingEdges = allRelations.stream()
                .filter(relation -> "PENDING".equals(relation.getReviewStatus()))
                .filter(relation -> allItemIds.contains(relation.getSourceKnowledgeId())
                        && allItemIds.contains(relation.getTargetKnowledgeId()))
                .count();
        GraphStatsResponse stats = new GraphStatsResponse(allItems.size(), (int) approvedNodes,
                allItems.size() - (int) approvedNodes, (int) approvedEdges, (int) pendingEdges);
        Map<String, Long> viewStats = statsService.stats(view, allItems, allRelations);
        return new KnowledgeGraphResponse(nodes, edges, stats,
                view.name().toLowerCase(Locale.ROOT), viewStats, truncated);
    }

    /**
     * 指定实体在哪些图谱视图中出现：综合探索始终包含，专业视图按实体类型映射。
     * 返回稳定的视图标识，供跨图谱跳转复用同一实体 ID。
     */
    public List<String> graphViews(Long knowledgeId, Long userId, String roleCode) {
        KnowledgeItem item = requireKnowledge(knowledgeId);
        accessGuard.require(item.getProjectId(), userId, roleCode);
        List<String> views = new ArrayList<>();
        views.add(GraphViewType.OVERVIEW.name().toLowerCase(Locale.ROOT));
        GraphViewCatalog.professionalViewsOfKnowledge(item.getKnowledgeType()).forEach(view ->
                views.add(view.name().toLowerCase(Locale.ROOT)));
        return views;
    }

    /** 关系详情：关系本身 + 可追溯的多条原文证据 */
    public KnowledgeRelationDetailResponse relationDetail(Long relationId, Long userId, String roleCode) {
        KnowledgeRelation relation = requireRelation(relationId, userId, roleCode);
        List<KnowledgeSourceResponse> evidence = sourceMapper.selectList(
                        new LambdaQueryWrapper<KnowledgeSource>()
                                .eq(KnowledgeSource::getRelationId, relationId)
                                .eq(KnowledgeSource::getDeleted, 0L)
                                .orderByAsc(KnowledgeSource::getId))
                .stream()
                .map(KnowledgeSourceResponse::from)
                .toList();
        return new KnowledgeRelationDetailResponse(
                toResponse(relation, titlesOf(relation.getProjectId())), evidence);
    }

    /**
     * 关系列表：审核面板按 PENDING 过滤；不传则返回全部。
     */
    public List<KnowledgeRelationResponse> listRelations(Long projectId, Long userId, String roleCode,
                                                         String reviewStatus) {
        accessGuard.require(projectId, userId, roleCode);
        List<KnowledgeRelation> relations = relationMapper.selectList(new LambdaQueryWrapper<KnowledgeRelation>()
                .eq(KnowledgeRelation::getProjectId, projectId)
                .eq(KnowledgeRelation::getDeleted, 0L)
                .eq(reviewStatus != null && !reviewStatus.isBlank(), KnowledgeRelation::getReviewStatus, reviewStatus)
                .orderByDesc(KnowledgeRelation::getId));
        Map<Long, String> titles = titlesOf(projectId);
        return relations.stream().map(relation -> toResponse(relation, titles)).toList();
    }

    /**
     * 单条知识的直接关联关系，供知识详情页展示前置/后续知识。
     */
    public List<KnowledgeRelationResponse> related(Long knowledgeId, Long userId, String roleCode) {
        KnowledgeItem item = requireKnowledge(knowledgeId);
        accessGuard.require(item.getProjectId(), userId, roleCode);
        List<KnowledgeRelation> relations = relationMapper.selectList(new LambdaQueryWrapper<KnowledgeRelation>()
                .eq(KnowledgeRelation::getProjectId, item.getProjectId())
                .eq(KnowledgeRelation::getDeleted, 0L)
                .eq(KnowledgeRelation::getReviewStatus, "APPROVED")
                .and(w -> w.eq(KnowledgeRelation::getSourceKnowledgeId, knowledgeId)
                        .or().eq(KnowledgeRelation::getTargetKnowledgeId, knowledgeId))
                .orderByDesc(KnowledgeRelation::getId));
        Map<Long, String> titles = titlesOf(item.getProjectId());
        return relations.stream().map(relation -> toResponse(relation, titles)).toList();
    }

    @Transactional(rollbackFor = Exception.class)
    public KnowledgeRelationResponse create(Long projectId, Long userId, String roleCode,
                                            KnowledgeRelationCreateRequest request) {
        accessGuard.require(projectId, userId, roleCode);
        if (request.sourceKnowledgeId().equals(request.targetKnowledgeId())) {
            // 与共享图谱侧保持一致：参数合法但违反业务约束，统一返回 42200
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "不能把知识关联到自身");
        }
        KnowledgeItem source = requireKnowledgeInProject(request.sourceKnowledgeId(), projectId);
        KnowledgeItem target = requireKnowledgeInProject(request.targetKnowledgeId(), projectId);
        String relationType = normalizeType(request.relationType());
        assertNotDuplicated(projectId, source.getId(), target.getId(), relationType, null);
        assertPaperInProject(request.paperId(), projectId);

        KnowledgeRelation relation = new KnowledgeRelation();
        relation.setProjectId(projectId);
        relation.setSourceKnowledgeId(source.getId());
        relation.setTargetKnowledgeId(target.getId());
        relation.setRelationType(relationType);
        relation.setLabel(blankToNull(request.label()));
        relation.setDescription(blankToNull(request.description()));
        relation.setSourceType("MANUAL");
        relation.setReviewStatus("APPROVED");
        relation.setPaperId(request.paperId());
        relation.setEvidenceText(blankToNull(request.evidenceText()));
        relation.setCreatedBy(userId);
        relation.setUpdatedBy(userId);
        relationMapper.insert(relation);
        // 人工关系直接生效，随关系提交的证据视为用户已确认
        evidenceService.append(relation, "APPROVED");
        eventPublisher.publishRelationUpsert(relation);
        auditService.record(userId, "KNOWLEDGE_RELATION_CREATE", "KNOWLEDGE_RELATION", relation.getId(),
                Map.of("projectId", projectId, "source", source.getId(), "target", target.getId(),
                        "type", relationType));
        return toResponse(relation, Map.of(source.getId(), source.getTitle(),
                target.getId(), target.getTitle()));
    }

    @Transactional(rollbackFor = Exception.class)
    public KnowledgeRelationResponse update(Long relationId, Long userId, String roleCode,
                                            KnowledgeRelationUpdateRequest request) {
        KnowledgeRelation relation = requireRelation(relationId, userId, roleCode);
        KnowledgeRelation patch = new KnowledgeRelation();
        patch.setId(relationId);
        if (request.relationType() != null && !request.relationType().isBlank()) {
            patch.setRelationType(normalizeType(request.relationType()));
        }
        patch.setLabel(blankToNull(request.label()));
        patch.setDescription(blankToNull(request.description()));
        patch.setUpdatedBy(userId);
        relationMapper.updateById(patch);
        KnowledgeRelation after = relationMapper.selectById(relationId);
        if ("APPROVED".equals(after.getReviewStatus())) {
            eventPublisher.publishRelationUpsert(after);
        }
        return toResponse(after, titlesOf(relation.getProjectId()));
    }

    @Transactional(rollbackFor = Exception.class)
    public void delete(Long relationId, Long userId, String roleCode) {
        KnowledgeRelation relation = requireRelation(relationId, userId, roleCode);
        KnowledgeRelation patch = new KnowledgeRelation();
        patch.setId(relationId);
        patch.setDeleted(relationId);
        patch.setUpdatedBy(userId);
        relationMapper.updateById(patch);
        evidenceService.deleteByRelation(relationId);
        if ("APPROVED".equals(relation.getReviewStatus())) {
            eventPublisher.publishRelationDelete(relation);
        }
        auditService.record(userId, "KNOWLEDGE_RELATION_DELETE", "KNOWLEDGE_RELATION", relationId,
                Map.of("projectId", relation.getProjectId()));
    }

    @Transactional(rollbackFor = Exception.class)
    public KnowledgeRelationResponse approve(Long relationId, Long userId, String roleCode, String note) {
        return review(relationId, userId, roleCode, "APPROVED", note);
    }

    @Transactional(rollbackFor = Exception.class)
    public KnowledgeRelationResponse reject(Long relationId, Long userId, String roleCode, String note) {
        if (note == null || note.isBlank()) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "驳回必须填写原因");
        }
        return review(relationId, userId, roleCode, "REJECTED", note);
    }

    /**
     * 批量审核候选关系：只处理当前项目中处于 PENDING 的关系，其余计入 skipped。
     * 批量驳回必须填写统一原因；结果一次性写审计。
     */
    @Transactional(rollbackFor = Exception.class)
    public BatchReviewResponse batchReviewRelations(Long projectId, Long userId, String roleCode,
                                                    BatchReviewRequest request) {
        accessGuard.require(projectId, userId, roleCode);
        String action = request.action() == null ? "" : request.action().trim().toUpperCase();
        if (!Set.of("APPROVE", "REJECT").contains(action)) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "不支持的审核动作：" + request.action());
        }
        String note = blankToNull(request.note());
        if ("REJECT".equals(action) && note == null) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "批量驳回必须填写原因");
        }
        List<Long> ids = request.ids().stream().filter(Objects::nonNull).distinct().toList();
        if (ids.isEmpty()) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "请选择要审核的关系");
        }
        List<KnowledgeRelation> relations = relationMapper.selectList(
                new LambdaQueryWrapper<KnowledgeRelation>()
                        .eq(KnowledgeRelation::getProjectId, projectId)
                        .eq(KnowledgeRelation::getDeleted, 0L)
                        .in(KnowledgeRelation::getId, ids));
        String status = "APPROVE".equals(action) ? "APPROVED" : "REJECTED";
        int reviewed = 0;
        List<KnowledgeRelation> reviewedRelations = new ArrayList<>();
        for (KnowledgeRelation relation : relations) {
            if (!"PENDING".equals(relation.getReviewStatus())) {
                continue;
            }
            KnowledgeRelation patch = new KnowledgeRelation();
            patch.setId(relation.getId());
            patch.setReviewStatus(status);
            patch.setReviewedBy(userId);
            patch.setReviewedAt(LocalDateTime.now());
            patch.setReviewNote(note);
            patch.setUpdatedBy(userId);
            relationMapper.updateById(patch);
            reviewedRelations.add(relationMapper.selectById(relation.getId()));
            reviewed++;
        }
        GraphProjectionEventPublisher.Batch batch = eventPublisher.batch(projectId);
        for (KnowledgeRelation relation : reviewedRelations) {
            if ("APPROVED".equals(relation.getReviewStatus())) {
                batch.relationUpsert(relation);
            } else {
                batch.relationDelete(relation.getId(), projectId,
                        relation.getSourceKnowledgeId(), relation.getTargetKnowledgeId());
            }
        }
        batch.commit();
        int skipped = ids.size() - reviewed;
        auditService.record(userId, "KNOWLEDGE_RELATION_BATCH_" + action, "PROJECT", projectId,
                Map.of("reviewed", reviewed, "skipped", skipped));
        return new BatchReviewResponse(reviewed, skipped);
    }

    /**
     * AI 关系推荐：只读取已审核知识，模型输出候选边，全部 PENDING 落库。
     * 模型返回的 ID 必须属于当前项目，且与已有关系/本次候选去重。
     */
    @Transactional(rollbackFor = Exception.class)
    public RelationSuggestResponse suggest(Long projectId, Long userId, String roleCode) {
        accessGuard.require(projectId, userId, roleCode);
        List<KnowledgeItem> approved = itemMapper.selectList(new LambdaQueryWrapper<KnowledgeItem>()
                .eq(KnowledgeItem::getProjectId, projectId)
                .eq(KnowledgeItem::getDeleted, 0L)
                .eq(KnowledgeItem::getReviewStatus, "APPROVED")
                .orderByDesc(KnowledgeItem::getId)
                .last("LIMIT " + SUGGEST_KNOWLEDGE_LIMIT));
        if (approved.size() < 2) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                    "至少需要 2 条已审核知识才能推荐关系，请先审核知识条目");
        }
        quotaService.consume(userId, "KNOWLEDGE_RELATION_SUGGEST", 1, "AI 知识关系推荐");
        Map<Long, KnowledgeItem> approvedMap = new LinkedHashMap<>();
        approved.forEach(item -> approvedMap.put(item.getId(), item));

        Map<Long, List<KnowledgeSource>> sourcesByKnowledge = loadSourcesById(approvedMap.keySet());
        Set<Long> projectPaperIds = projectPaperIds(projectId);
        String userPrompt = buildSuggestPrompt(approved, sourcesByKnowledge);
        String raw;
        try {
            raw = modelClient.complete(promptTemplates.relations(), userPrompt);
        } catch (RuntimeException ex) {
            throw new BusinessException(ResultCode.MODEL_CALL_FAILED, "模型调用失败，请稍后重试");
        }
        List<Map<String, Object>> candidates = parseRelations(raw);

        Set<String> existingKeys = new HashSet<>();
        relationMapper.selectList(new LambdaQueryWrapper<KnowledgeRelation>()
                        .eq(KnowledgeRelation::getProjectId, projectId)
                        .eq(KnowledgeRelation::getDeleted, 0L))
                .forEach(relation -> existingKeys.add(key(relation.getSourceKnowledgeId(),
                        relation.getTargetKnowledgeId(), relation.getRelationType())));

        List<KnowledgeRelationResponse> created = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        candidates.sort((left, right) ->
                Double.compare(confidenceValue(right.get("confidence")), confidenceValue(left.get("confidence"))));
        for (Map<String, Object> node : candidates) {
            Long sourceId = toLong(node.get("sourceId"));
            Long targetId = toLong(node.get("targetId"));
            if (sourceId == null || targetId == null || sourceId.equals(targetId)
                    || !approvedMap.containsKey(sourceId) || !approvedMap.containsKey(targetId)) {
                continue;
            }
            String relationType = normalizeAiRelationType(stringValue(node.get("relationType")));
            if (relationType == null) {
                continue;
            }
            String candidateKey = key(sourceId, targetId, relationType);
            if (existingKeys.contains(candidateKey) || !seen.add(candidateKey)) {
                continue;
            }
            KnowledgeRelation relation = new KnowledgeRelation();
            relation.setProjectId(projectId);
            relation.setSourceKnowledgeId(sourceId);
            relation.setTargetKnowledgeId(targetId);
            relation.setRelationType(relationType);
            relation.setLabel(truncate(stringValue(node.get("label")), 255));
            relation.setDescription(truncate(stringValue(node.get("description")), 1000));
            relation.setSourceType("AI_SUGGESTED");
            relation.setReviewStatus("PENDING");
            relation.setConfidence(toConfidence(node.get("confidence")));
            Long sourcePaperId = toLong(node.get("sourcePaperId"));
            if (sourcePaperId != null && projectPaperIds.contains(sourcePaperId)) {
                relation.setPaperId(sourcePaperId);
            }
            relation.setEvidenceText(truncate(stringValue(node.get("evidenceText")), 2000));
            relation.setEvidencePage(toInteger(node.get("evidencePage")));
            relation.setJudgmentType(KnowledgeRelationTypes.normalizeJudgmentType(
                    stringValue(node.get("evidenceType"))));
            relation.setCreatedBy(userId);
            relation.setUpdatedBy(userId);
            relationMapper.insert(relation);
            // AI 生成的证据独立审核，不随关系确认自动通过
            evidenceService.append(relation, "PENDING");
            created.add(toResponse(relation, Map.of(sourceId, approvedMap.get(sourceId).getTitle(),
                    targetId, approvedMap.get(targetId).getTitle())));
            if (created.size() >= SUGGEST_MAX_RELATIONS) {
                break;
            }
        }
        log.info("AI 关系推荐完成 projectId={} created={}", projectId, created.size());
        auditService.record(userId, "KNOWLEDGE_RELATION_SUGGEST", "PROJECT", projectId,
                Map.of("created", created.size()));
        return new RelationSuggestResponse(created.size(), created);
    }

    @Transactional(rollbackFor = Exception.class)
    public GraphImportResponse importGraph(Long projectId, Long userId, String roleCode,
                                           GraphImportRequest request) {
        accessGuard.require(projectId, userId, roleCode);
        List<KnowledgeItem> existing = listProjectKnowledge(projectId);
        Map<Long, KnowledgeItem> byId = new LinkedHashMap<>();
        Map<String, KnowledgeItem> byTitle = new LinkedHashMap<>();
        existing.forEach(item -> {
            byId.put(item.getId(), item);
            byTitle.putIfAbsent(item.getTitle().trim(), item);
        });

        int createdNodes = 0;
        int reusedNodes = 0;
        List<KnowledgeItem> createdNodeItems = new ArrayList<>();
        if (request.nodes() != null) {
            for (ImportNode node : request.nodes()) {
                String title = node.title() == null ? null : node.title().trim();
                if (title == null || title.isEmpty()) {
                    continue;
                }
                KnowledgeItem matched = resolveNode(node.id(), title, byId, byTitle, projectId);
                if (matched != null) {
                    reusedNodes++;
                    continue;
                }
                KnowledgeItem created = createImportedNode(projectId, userId, title, node.alias(),
                        node.content() == null || node.content().isBlank() ? title : node.content(),
                        node.knowledgeType(), node.reviewStatus());
                byId.put(created.getId(), created);
                byTitle.putIfAbsent(title, created);
                createdNodeItems.add(created);
                createdNodes++;
            }
        }

        int createdEdges = 0;
        int skippedEdges = 0;
        List<KnowledgeRelation> createdRelations = new ArrayList<>();
        Set<String> knownKeys = new HashSet<>();
        relationMapper.selectList(new LambdaQueryWrapper<KnowledgeRelation>()
                        .eq(KnowledgeRelation::getProjectId, projectId)
                        .eq(KnowledgeRelation::getDeleted, 0L))
                .forEach(relation -> knownKeys.add(key(relation.getSourceKnowledgeId(),
                        relation.getTargetKnowledgeId(), relation.getRelationType())));
        if (request.edges() != null) {
            for (ImportEdge edge : request.edges()) {
                KnowledgeItem source = resolveEndpoint(projectId, userId, edge.sourceId(), edge.sourceTitle(),
                        byId, byTitle);
                KnowledgeItem target = resolveEndpoint(projectId, userId, edge.targetId(), edge.targetTitle(),
                        byId, byTitle);
                if (source == null || target == null || source.getId().equals(target.getId())) {
                    skippedEdges++;
                    continue;
                }
                String relationType = importRelationType(edge.relationType());
                String edgeKey = key(source.getId(), target.getId(), relationType);
                if (!knownKeys.add(edgeKey)) {
                    skippedEdges++;
                    continue;
                }
                KnowledgeRelation relation = new KnowledgeRelation();
                relation.setProjectId(projectId);
                relation.setSourceKnowledgeId(source.getId());
                relation.setTargetKnowledgeId(target.getId());
                relation.setRelationType(relationType);
                relation.setLabel(truncate(edge.label(), 255));
                relation.setDescription(truncate(edge.description(), 1000));
                relation.setSourceType("IMPORTED");
                relation.setReviewStatus("APPROVED");
                relation.setConfidence(toConfidence(edge.confidence()));
                relation.setCreatedBy(userId);
                relation.setUpdatedBy(userId);
                relationMapper.insert(relation);
                createdRelations.add(relation);
                createdEdges++;
            }
        }
        GraphProjectionEventPublisher.Batch batch = eventPublisher.batch(projectId);
        createdNodeItems.forEach(batch::nodeUpsert);
        createdRelations.forEach(batch::relationUpsert);
        batch.commit();
        log.info("知识图谱导入完成 projectId={} nodes={} edges={}", projectId, createdNodes, createdEdges);
        auditService.record(userId, "KNOWLEDGE_GRAPH_IMPORT", "PROJECT", projectId,
                Map.of("createdNodes", createdNodes, "createdEdges", createdEdges,
                        "reusedNodes", reusedNodes, "skippedEdges", skippedEdges));
        return new GraphImportResponse(createdNodes, reusedNodes, createdEdges, skippedEdges);
    }

    private KnowledgeItem resolveNode(Long id, String title, Map<Long, KnowledgeItem> byId,
                                      Map<String, KnowledgeItem> byTitle, Long projectId) {
        if (id != null) {
            KnowledgeItem item = byId.get(id);
            if (item != null) {
                return item;
            }
        }
        return byTitle.get(title);
    }

    private KnowledgeItem resolveEndpoint(Long projectId, Long userId, Long id, String title,
                                          Map<Long, KnowledgeItem> byId,
                                          Map<String, KnowledgeItem> byTitle) {
        if (id != null && byId.containsKey(id)) {
            return byId.get(id);
        }
        String safeTitle = title == null ? null : title.trim();
        if (safeTitle == null || safeTitle.isEmpty()) {
            return null;
        }
        KnowledgeItem item = byTitle.get(safeTitle);
        if (item != null) {
            return item;
        }
        KnowledgeItem created = createImportedNode(projectId, userId, safeTitle, null, safeTitle,
                "CONCEPT", "PENDING");
        byId.put(created.getId(), created);
        byTitle.put(safeTitle, created);
        return created;
    }

    private KnowledgeItem createImportedNode(Long projectId, Long userId, String title, String alias,
                                             String content, String knowledgeType, String reviewStatus) {
        KnowledgeItem item = new KnowledgeItem();
        item.setProjectId(projectId);
        item.setTitle(truncate(title, 255));
        item.setAlias(truncate(blankToNull(alias), 255));
        item.setContent(content);
        item.setKnowledgeType(importKnowledgeType(knowledgeType));
        item.setSourceType("IMPORTED");
        item.setReviewStatus(importReviewStatus(reviewStatus));
        item.setCreatedBy(userId);
        item.setUpdatedBy(userId);
        itemMapper.insert(item);
        return item;
    }

    private String importKnowledgeType(String type) {
        return KnowledgeTypes.normalize(type, "CONCEPT");
    }

    private String importReviewStatus(String status) {
        if (status == null || status.isBlank()) {
            return "PENDING";
        }
        String upper = status.trim().toUpperCase();
        return switch (upper) {
            case "APPROVED", "REJECTED", "PENDING" -> upper;
            default -> "PENDING";
        };
    }

    private String importRelationType(String type) {
        return KnowledgeRelationTypes.normalize(type, KnowledgeRelationTypes.DEFAULT);
    }

    private BigDecimal toConfidence(Double value) {
        if (value == null) {
            return null;
        }
        double raw = Math.max(0d, Math.min(1d, value));
        return BigDecimal.valueOf(raw).setScale(3, RoundingMode.HALF_UP);
    }

    private KnowledgeRelationResponse review(Long relationId, Long userId, String roleCode,
                                             String status, String note) {
        KnowledgeRelation relation = requireRelation(relationId, userId, roleCode);
        if (!"PENDING".equals(relation.getReviewStatus())) {
            throw new BusinessException(ResultCode.STATE_CONFLICT, "只有待审核关系可以审核");
        }
        KnowledgeRelation patch = new KnowledgeRelation();
        patch.setId(relationId);
        patch.setReviewStatus(status);
        patch.setReviewedBy(userId);
        patch.setReviewedAt(LocalDateTime.now());
        patch.setReviewNote(note);
        patch.setUpdatedBy(userId);
        relationMapper.updateById(patch);
        KnowledgeRelation after = relationMapper.selectById(relationId);
        if ("APPROVED".equals(after.getReviewStatus())) {
            eventPublisher.publishRelationUpsert(after);
        } else {
            eventPublisher.publishRelationDelete(after);
        }
        auditService.record(userId, "KNOWLEDGE_RELATION_" + status, "KNOWLEDGE_RELATION", relationId,
                Map.of("note", note == null ? "" : note));
        return toResponse(after, titlesOf(relation.getProjectId()));
    }

    private String buildSuggestPrompt(List<KnowledgeItem> approved,
                                      Map<Long, List<KnowledgeSource>> sourcesByKnowledge) {
        StringBuilder builder = new StringBuilder("项目已审核知识清单（只能使用下列 ID）：\n");
        for (KnowledgeItem item : approved) {
            builder.append("ID=").append(item.getId())
                    .append(" | 类型=").append(item.getKnowledgeType())
                    .append(" | 标题=").append(safe(item.getTitle()))
                    .append(" | 摘要=").append(truncate(safe(item.getContent()).replaceAll("\\s+", " "),
                            CONTENT_PREVIEW));
            List<KnowledgeSource> sources = sourcesByKnowledge.getOrDefault(item.getId(), List.of());
            List<Long> sourcePaperIds = sources.stream().map(KnowledgeSource::getPaperId)
                    .filter(Objects::nonNull).distinct().limit(2).toList();
            if (!sourcePaperIds.isEmpty()) {
                String joinedPaperIds = sourcePaperIds.stream().map(String::valueOf)
                        .reduce((left, right) -> left + "," + right).orElse("");
                builder.append(" | 来源论文=").append(joinedPaperIds);
            }
            String evidence = sources.stream().map(KnowledgeSource::getEvidenceText)
                    .filter(Objects::nonNull).filter(text -> !text.isBlank())
                    .findFirst().orElse(null);
            if (evidence != null) {
                builder.append(" | 证据=").append(truncate(evidence.replaceAll("\\s+", " "), 120));
            }
            builder.append('\n');
        }
        return builder.toString();
    }

    private Map<Long, List<KnowledgeSource>> loadSourcesById(Set<Long> knowledgeIds) {
        Map<Long, List<KnowledgeSource>> result = new HashMap<>();
        if (knowledgeIds.isEmpty()) {
            return result;
        }
        sourceMapper.selectList(new LambdaQueryWrapper<KnowledgeSource>()
                        .in(KnowledgeSource::getKnowledgeId, knowledgeIds)
                        .eq(KnowledgeSource::getDeleted, 0L)
                        .orderByAsc(KnowledgeSource::getId))
                .forEach(source -> result.computeIfAbsent(source.getKnowledgeId(),
                        key -> new ArrayList<>()).add(source));
        return result;
    }

    private Set<Long> projectPaperIds(Long projectId) {
        Set<Long> result = new HashSet<>();
        projectPaperMapper.selectList(new LambdaQueryWrapper<ProjectPaper>()
                        .eq(ProjectPaper::getProjectId, projectId)
                        .eq(ProjectPaper::getDeleted, 0L))
                .forEach(link -> result.add(link.getPaperId()));
        return result;
    }

    private double confidenceValue(Object value) {
        return value instanceof Number number ? number.doubleValue() : 0d;
    }

    private List<Map<String, Object>> parseRelations(String raw) {
        if (raw == null) {
            return List.of();
        }
        int start = raw.indexOf('{');
        int end = raw.lastIndexOf('}');
        if (start < 0 || end <= start) {
            return List.of();
        }
        Map<?, ?> parsed = JsonUtils.fromJson(raw.substring(start, end + 1), Map.class);
        if (parsed == null || !(parsed.get("relations") instanceof List<?> list)) {
            return List.of();
        }
        List<Map<String, Object>> result = new ArrayList<>();
        for (Object element : list) {
            if (element instanceof Map<?, ?> node) {
                @SuppressWarnings("unchecked")
                Map<String, Object> typed = (Map<String, Object>) node;
                result.add(typed);
            }
        }
        return result;
    }

    private Map<Long, Integer> countSources(Set<Long> knowledgeIds) {
        if (knowledgeIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, Integer> counts = new HashMap<>();
        sourceMapper.selectList(new LambdaQueryWrapper<KnowledgeSource>()
                        .in(KnowledgeSource::getKnowledgeId, knowledgeIds)
                        .eq(KnowledgeSource::getDeleted, 0L))
                .forEach(source -> counts.merge(source.getKnowledgeId(), 1, Integer::sum));
        return counts;
    }

    private List<KnowledgeItem> listProjectKnowledge(Long projectId) {
        return itemMapper.selectList(new LambdaQueryWrapper<KnowledgeItem>()
                .eq(KnowledgeItem::getProjectId, projectId)
                .eq(KnowledgeItem::getDeleted, 0L)
                .orderByDesc(KnowledgeItem::getId));
    }

    private Map<Long, String> titlesOf(Long projectId) {
        Map<Long, String> titles = new HashMap<>();
        listProjectKnowledge(projectId).forEach(item -> titles.put(item.getId(), item.getTitle()));
        return titles;
    }

    private KnowledgeItem requireKnowledge(Long knowledgeId) {
        KnowledgeItem item = itemMapper.selectById(knowledgeId);
        if (item == null || (item.getDeleted() != null && item.getDeleted() != 0L)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "知识条目不存在或已删除");
        }
        return item;
    }

    private KnowledgeItem requireKnowledgeInProject(Long knowledgeId, Long projectId) {
        KnowledgeItem item = requireKnowledge(knowledgeId);
        if (!item.getProjectId().equals(projectId)) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "知识条目不属于当前项目");
        }
        return item;
    }

    private KnowledgeRelation requireRelation(Long relationId, Long userId, String roleCode) {
        KnowledgeRelation relation = relationMapper.selectById(relationId);
        if (relation == null || (relation.getDeleted() != null && relation.getDeleted() != 0L)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "知识关系不存在或已删除");
        }
        accessGuard.require(relation.getProjectId(), userId, roleCode);
        return relation;
    }

    private void assertNotDuplicated(Long projectId, Long sourceId, Long targetId,
                                     String relationType, Long excludeId) {
        Long count = relationMapper.selectCount(new LambdaQueryWrapper<KnowledgeRelation>()
                .eq(KnowledgeRelation::getProjectId, projectId)
                .eq(KnowledgeRelation::getSourceKnowledgeId, sourceId)
                .eq(KnowledgeRelation::getTargetKnowledgeId, targetId)
                .eq(KnowledgeRelation::getRelationType, relationType)
                .eq(KnowledgeRelation::getDeleted, 0L)
                .ne(excludeId != null, KnowledgeRelation::getId, excludeId));
        if (count != null && count > 0) {
            throw new BusinessException(ResultCode.STATE_CONFLICT, "相同的知识关系已存在");
        }
    }

    private void assertPaperInProject(Long paperId, Long projectId) {
        if (paperId == null) {
            return;
        }
        Long count = projectPaperMapper.selectCount(new LambdaQueryWrapper<ProjectPaper>()
                .eq(ProjectPaper::getProjectId, projectId)
                .eq(ProjectPaper::getPaperId, paperId)
                .eq(ProjectPaper::getDeleted, 0L));
        if (count == null || count == 0) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "证据文献不属于当前项目");
        }
    }

    private KnowledgeRelationResponse toResponse(KnowledgeRelation relation, Map<Long, String> titles) {
        return new KnowledgeRelationResponse(relation.getId(), relation.getProjectId(),
                relation.getSourceKnowledgeId(), relation.getTargetKnowledgeId(),
                titles.getOrDefault(relation.getSourceKnowledgeId(), ""),
                titles.getOrDefault(relation.getTargetKnowledgeId(), ""),
                relation.getRelationType(), relation.getLabel(), relation.getDescription(),
                relation.getSourceType(), relation.getReviewStatus(), relation.getConfidence(),
                relation.getPaperId(), relation.getEvidenceText(), relation.getEvidencePage(),
                relation.getEvidenceChunkId(), relation.getJudgmentType(),
                relation.getCreatedAt(), relation.getUpdatedAt());
    }

    private GraphViewType resolveView(String raw) {
        return GraphQueryNormalizer.resolveView(raw);
    }

    private String normalizeKnowledgeTypeFilter(String type) {
        return GraphQueryNormalizer.normalizeKnowledgeTypeFilter(type);
    }

    private String normalizeRelationTypeFilter(String type) {
        return GraphQueryNormalizer.normalizeRelationTypeFilter(type);
    }

    private String normalizeReviewStatusFilter(String status) {
        return GraphQueryNormalizer.normalizeReviewStatusFilter(status);
    }

    private boolean matchesKeyword(KnowledgeItem item, String keyword) {
        if (keyword == null) {
            return true;
        }
        String lower = keyword.toLowerCase(Locale.ROOT);
        return containsIgnoreCase(item.getTitle(), lower)
                || containsIgnoreCase(item.getAlias(), lower)
                || containsIgnoreCase(item.getContent(), lower);
    }

    private boolean containsIgnoreCase(String text, String lowerKeyword) {
        return text != null && text.toLowerCase(Locale.ROOT).contains(lowerKeyword);
    }

    /** 指定论文提及的知识实体 ID */
    private Set<Long> knowledgeIdsOfPaper(Long paperId) {
        return sourceMapper.selectList(new LambdaQueryWrapper<KnowledgeSource>()
                        .eq(KnowledgeSource::getPaperId, paperId)
                        .isNotNull(KnowledgeSource::getKnowledgeId)
                        .eq(KnowledgeSource::getDeleted, 0L))
                .stream()
                .map(KnowledgeSource::getKnowledgeId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
    }

    /** 指定论文支撑的知识关系 ID */
    private Set<Long> relationIdsOfPaper(Long paperId) {
        return sourceMapper.selectList(new LambdaQueryWrapper<KnowledgeSource>()
                        .eq(KnowledgeSource::getPaperId, paperId)
                        .isNotNull(KnowledgeSource::getRelationId)
                        .eq(KnowledgeSource::getDeleted, 0L))
                .stream()
                .map(KnowledgeSource::getRelationId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
    }

    private Set<Long> idsOf(List<KnowledgeItem> items) {
        Set<Long> ids = new HashSet<>();
        for (KnowledgeItem item : items) {
            if (item.getId() != null) {
                ids.add(item.getId());
            }
        }
        return ids;
    }

    /** 以指定节点为中心做无向 BFS，返回 1-2 跳可达节点，保证上下游步骤都可查看 */
    private Set<Long> reachableNodeIds(Long centerId, int depth, List<KnowledgeRelation> relations) {
        Map<Long, Set<Long>> adjacency = new HashMap<>();
        for (KnowledgeRelation relation : relations) {
            Long source = relation.getSourceKnowledgeId();
            Long target = relation.getTargetKnowledgeId();
            if (source == null || target == null) {
                continue;
            }
            adjacency.computeIfAbsent(source, key -> new HashSet<>()).add(target);
            adjacency.computeIfAbsent(target, key -> new HashSet<>()).add(source);
        }
        Set<Long> visited = new HashSet<>();
        visited.add(centerId);
        List<Long> frontier = List.of(centerId);
        for (int step = 0; step < depth && !frontier.isEmpty(); step++) {
            List<Long> next = new ArrayList<>();
            for (Long id : frontier) {
                for (Long neighbor : adjacency.getOrDefault(id, Set.of())) {
                    if (visited.add(neighbor)) {
                        next.add(neighbor);
                    }
                }
            }
            frontier = next;
        }
        return visited;
    }

    private String normalizeType(String type) {
        if (type == null || type.isBlank()) {
            return KnowledgeRelationTypes.DEFAULT;
        }
        String upper = type.trim().toUpperCase();
        if (!KnowledgeRelationTypes.isValid(upper)) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "不支持的关系类型：" + type);
        }
        return upper;
    }

    private String normalizeAiRelationType(String type) {
        return KnowledgeRelationTypes.normalizeAiType(type);
    }

    private String key(Long sourceId, Long targetId, String relationType) {
        return sourceId + ":" + targetId + ":" + relationType;
    }

    private Integer toInteger(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return Integer.parseInt(text.trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private Long toLong(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return Long.parseLong(text.trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private BigDecimal toConfidence(Object value) {
        if (value instanceof Number number) {
            double raw = Math.max(0d, Math.min(1d, number.doubleValue()));
            return BigDecimal.valueOf(raw).setScale(3, RoundingMode.HALF_UP);
        }
        return null;
    }

    private String stringValue(Object value) {
        if (value == null) {
            return null;
        }
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? null : text;
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private String safe(String value) {
        return value == null ? "" : value;
    }

    private String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() > max ? value.substring(0, max) : value;
    }
}
