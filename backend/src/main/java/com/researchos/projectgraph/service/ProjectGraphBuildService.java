package com.researchos.projectgraph.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.researchos.audit.AuditService;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.common.util.JsonUtils;
import com.researchos.graph.KnowledgeRelationTypes;
import com.researchos.literature.Paper;
import com.researchos.literature.ProjectPaper;
import com.researchos.literature.mapper.PaperMapper;
import com.researchos.literature.mapper.ProjectPaperMapper;
import com.researchos.model.EffectiveModelResolver;
import com.researchos.model.PromptTemplates;
import com.researchos.papergraph.PaperGraphFormal;
import com.researchos.papergraph.PaperGraphFormalEvidence;
import com.researchos.papergraph.PaperGraphFormalNode;
import com.researchos.papergraph.PaperGraphFormalRelation;
import com.researchos.papergraph.mapper.PaperGraphFormalEvidenceMapper;
import com.researchos.papergraph.mapper.PaperGraphFormalMapper;
import com.researchos.papergraph.mapper.PaperGraphFormalNodeMapper;
import com.researchos.papergraph.mapper.PaperGraphFormalRelationMapper;
import com.researchos.project.ProjectAccessGuard;
import com.researchos.projectgraph.dto.ProjectGraphDtos;
import com.researchos.projectgraph.mapper.ProjectGraphMapper;
import com.researchos.projectgraph.mapper.ProjectGraphMergeCandidateMapper;
import com.researchos.projectgraph.mapper.ProjectGraphNodeMapper;
import com.researchos.projectgraph.mapper.ProjectGraphNodeSourceMapper;
import com.researchos.projectgraph.mapper.ProjectGraphRelationMapper;
import com.researchos.projectgraph.mapper.ProjectGraphRelationSourceMapper;
import com.researchos.projectgraph.mapper.ProjectGraphVersionMapper;
import com.researchos.projectgraph.mapper.ProjectGraphVersionPaperMapper;
import com.researchos.projectgraph.model.ProjectGraph;
import com.researchos.projectgraph.model.ProjectGraphMergeCandidate;
import com.researchos.projectgraph.model.ProjectGraphNode;
import com.researchos.projectgraph.model.ProjectGraphNodeSource;
import com.researchos.projectgraph.model.ProjectGraphRelation;
import com.researchos.projectgraph.model.ProjectGraphRelationSource;
import com.researchos.projectgraph.model.ProjectGraphVersion;
import com.researchos.projectgraph.model.ProjectGraphVersionPaper;
import com.researchos.quota.QuotaService;
import com.researchos.task.TaskRecord;
import com.researchos.task.TaskService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 项目级知识图谱构建：聚合选定论文的单篇正式图谱 → AI 实体消歧 → AI 跨论文关系 →
 * 关系与证据校验 → MySQL 草稿 + Neo4j 版本子图。V1.0 仅支持 FULL 全量构建。
 */
@Service
public class ProjectGraphBuildService {

    private static final Logger log = LoggerFactory.getLogger(ProjectGraphBuildService.class);
    private static final String STATUS_DRAFT = "DRAFT";
    private static final String STATUS_FAILED = "FAILED";
    private static final String STATUS_PUBLISHED = "PUBLISHED";
    private static final String STATUS_ARCHIVED = "ARCHIVED";
    private static final BigDecimal AUTO_MERGE_CONFIDENCE = BigDecimal.valueOf(0.85);
    private static final BigDecimal CANDIDATE_SIMILARITY = BigDecimal.valueOf(0.55);
    private static final int MAX_PAIRS = 40;
    private static final int MAX_ENTITY_FOR_RELATION = 40;

    private final ProjectAccessGuard accessGuard;
    private final ProjectPaperMapper projectPaperMapper;
    private final PaperMapper paperMapper;
    private final PaperGraphFormalMapper formalMapper;
    private final PaperGraphFormalNodeMapper formalNodeMapper;
    private final PaperGraphFormalRelationMapper formalRelationMapper;
    private final PaperGraphFormalEvidenceMapper formalEvidenceMapper;
    private final ProjectGraphMapper graphMapper;
    private final ProjectGraphVersionMapper versionMapper;
    private final ProjectGraphVersionPaperMapper versionPaperMapper;
    private final ProjectGraphNodeMapper nodeMapper;
    private final ProjectGraphNodeSourceMapper nodeSourceMapper;
    private final ProjectGraphRelationMapper relationMapper;
    private final ProjectGraphRelationSourceMapper relationSourceMapper;
    private final ProjectGraphMergeCandidateMapper mergeCandidateMapper;
    private final ProjectGraphNeo4jWriter neo4jWriter;
    private final TaskService taskService;
    private final EffectiveModelResolver modelResolver;
    private final PromptTemplates promptTemplates;
    private final QuotaService quotaService;
    private final AuditService auditService;
    private final TransactionTemplate transactionTemplate;

    public ProjectGraphBuildService(ProjectAccessGuard accessGuard,
                                    ProjectPaperMapper projectPaperMapper,
                                    PaperMapper paperMapper,
                                    PaperGraphFormalMapper formalMapper,
                                    PaperGraphFormalNodeMapper formalNodeMapper,
                                    PaperGraphFormalRelationMapper formalRelationMapper,
                                    PaperGraphFormalEvidenceMapper formalEvidenceMapper,
                                    ProjectGraphMapper graphMapper,
                                    ProjectGraphVersionMapper versionMapper,
                                    ProjectGraphVersionPaperMapper versionPaperMapper,
                                    ProjectGraphNodeMapper nodeMapper,
                                    ProjectGraphNodeSourceMapper nodeSourceMapper,
                                    ProjectGraphRelationMapper relationMapper,
                                    ProjectGraphRelationSourceMapper relationSourceMapper,
                                    ProjectGraphMergeCandidateMapper mergeCandidateMapper,
                                    ProjectGraphNeo4jWriter neo4jWriter,
                                    TaskService taskService,
                                    EffectiveModelResolver modelResolver,
                                    PromptTemplates promptTemplates,
                                    QuotaService quotaService,
                                    AuditService auditService,
                                    PlatformTransactionManager transactionManager) {
        this.accessGuard = accessGuard;
        this.projectPaperMapper = projectPaperMapper;
        this.paperMapper = paperMapper;
        this.formalMapper = formalMapper;
        this.formalNodeMapper = formalNodeMapper;
        this.formalRelationMapper = formalRelationMapper;
        this.formalEvidenceMapper = formalEvidenceMapper;
        this.graphMapper = graphMapper;
        this.versionMapper = versionMapper;
        this.versionPaperMapper = versionPaperMapper;
        this.nodeMapper = nodeMapper;
        this.nodeSourceMapper = nodeSourceMapper;
        this.relationMapper = relationMapper;
        this.relationSourceMapper = relationSourceMapper;
        this.mergeCandidateMapper = mergeCandidateMapper;
        this.neo4jWriter = neo4jWriter;
        this.taskService = taskService;
        this.modelResolver = modelResolver;
        this.promptTemplates = promptTemplates;
        this.quotaService = quotaService;
        this.auditService = auditService;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    // ------------------------------------------------------------------ 请求构建

    public ProjectGraphDtos.BuildResponse requestBuild(Long projectId, Long userId, String roleCode,
                                                       ProjectGraphDtos.BuildRequest request) {
        accessGuard.require(projectId, userId, roleCode);
        String buildType = request.buildType() == null || request.buildType().isBlank()
                ? "FULL" : request.buildType().trim().toUpperCase(Locale.ROOT);
        if (!"FULL".equals(buildType)) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "当前版本仅支持全量构建（FULL），增量构建后续开放");
        }
        String scopeType = request.scopeType() == null ? "ALL" : request.scopeType().trim().toUpperCase(Locale.ROOT);
        if (!"ALL".equals(scopeType) && !"CUSTOM".equals(scopeType)) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "不支持的论文范围类型：" + request.scopeType());
        }
        List<Long> projectPaperIds = projectPaperMapper.selectList(new LambdaQueryWrapper<ProjectPaper>()
                        .eq(ProjectPaper::getProjectId, projectId)
                        .eq(ProjectPaper::getDeleted, 0L))
                .stream().map(ProjectPaper::getPaperId).filter(java.util.Objects::nonNull).distinct().toList();
        if (projectPaperIds.isEmpty()) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "项目内暂无文献，无法构建项目图谱");
        }
        List<PaperGraphFormal> formals = formalMapper.selectList(new LambdaQueryWrapper<PaperGraphFormal>()
                .eq(PaperGraphFormal::getProjectId, projectId)
                .eq(PaperGraphFormal::getStatus, "ACTIVE")
                .eq(PaperGraphFormal::getDeleted, 0L)
                .in(PaperGraphFormal::getPaperId, projectPaperIds));
        Map<Long, PaperGraphFormal> formalByPaper = new LinkedHashMap<>();
        for (PaperGraphFormal formal : formals) {
            formalByPaper.putIfAbsent(formal.getPaperId(), formal);
        }
        List<Long> selectedPaperIds = new ArrayList<>();
        if ("CUSTOM".equals(scopeType)) {
            List<Long> requested = request.paperIds() == null ? List.of() : request.paperIds();
            if (requested.isEmpty()) {
                throw new BusinessException(ResultCode.PARAM_INVALID, "自定义范围至少选择一篇论文");
            }
            List<Long> invalid = new ArrayList<>();
            for (Long paperId : requested.stream().distinct().toList()) {
                if (!projectPaperIds.contains(paperId) || !formalByPaper.containsKey(paperId)) {
                    invalid.add(paperId);
                } else {
                    selectedPaperIds.add(paperId);
                }
            }
            if (!invalid.isEmpty()) {
                throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                        "所选论文尚未生成单篇正式图谱或不属于当前项目：" + invalid);
            }
        } else {
            for (Long paperId : projectPaperIds) {
                if (formalByPaper.containsKey(paperId)) {
                    selectedPaperIds.add(paperId);
                }
            }
            if (selectedPaperIds.isEmpty()) {
                throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                        "项目内尚无已完成单篇正式图谱的论文，请先生成并审核通过单篇图谱");
            }
        }
        if (taskService.hasActiveProjectGraphBuild(projectId)) {
            throw new BusinessException(ResultCode.STATE_CONFLICT, "当前项目已有进行中的项目图谱构建任务");
        }
        Long modelProfileId = modelResolver.resolveProfileId(userId, null, projectId, null);
        LocalDateTime now = LocalDateTime.now();
        ProjectGraph graph = graphMapper.selectOne(new LambdaQueryWrapper<ProjectGraph>()
                .eq(ProjectGraph::getProjectId, projectId)
                .eq(ProjectGraph::getDeleted, 0L)
                .orderByDesc(ProjectGraph::getId)
                .last("LIMIT 1"));
        if (graph == null) {
            graph = new ProjectGraph();
            graph.setProjectId(projectId);
            graph.setName(trimToNull(request.graphName()) == null ? "项目知识图谱" : trimToNull(request.graphName()));
            graph.setResearchTopic(trimToNull(request.researchTopic()));
            graph.setDescription(trimToNull(request.description()));
            graph.setStatus("BUILDING");
            graph.setUpdateStatus("NO_UPDATE");
            graph.setCreatedBy(userId);
            graph.setUpdatedBy(userId);
            graphMapper.insert(graph);
        } else {
            ProjectGraph patch = new ProjectGraph();
            patch.setId(graph.getId());
            if (trimToNull(request.graphName()) != null) {
                patch.setName(trimToNull(request.graphName()));
            }
            if (trimToNull(request.researchTopic()) != null) {
                patch.setResearchTopic(trimToNull(request.researchTopic()));
            }
            if (trimToNull(request.description()) != null) {
                patch.setDescription(trimToNull(request.description()));
            }
            patch.setStatus("BUILDING");
            patch.setUpdatedBy(userId);
            graphMapper.updateById(patch);
            if (trimToNull(request.graphName()) != null) {
                graph.setName(trimToNull(request.graphName()));
            }
        }
        int nextNo = versionMapper.selectList(new LambdaQueryWrapper<ProjectGraphVersion>()
                        .eq(ProjectGraphVersion::getGraphId, graph.getId())
                        .eq(ProjectGraphVersion::getDeleted, 0L))
                .stream().map(ProjectGraphVersion::getVersionNo).filter(java.util.Objects::nonNull)
                .max(Integer::compareTo).orElse(0) + 1;
        ProjectGraphVersion version = new ProjectGraphVersion();
        version.setGraphId(graph.getId());
        version.setProjectId(projectId);
        version.setVersionNo(nextNo);
        version.setBaseVersionId(graph.getCurrentPublishedVersionId());
        version.setBuildType("FULL");
        version.setStatus(STATUS_DRAFT);
        version.setSourcePaperCount(selectedPaperIds.size());
        version.setNodeCount(0);
        version.setRelationCount(0);
        version.setCreatedBy(userId);
        version.setUpdatedBy(userId);
        versionMapper.insert(version);
        for (Long paperId : selectedPaperIds) {
            PaperGraphFormal formal = formalByPaper.get(paperId);
            ProjectGraphVersionPaper row = new ProjectGraphVersionPaper();
            row.setVersionId(version.getId());
            row.setPaperId(paperId);
            row.setFormalId(formal.getId());
            row.setFormalRevision(formal.getRevision());
            versionPaperMapper.insert(row);
        }
        ProjectGraph graphPatch = new ProjectGraph();
        graphPatch.setId(graph.getId());
        graphPatch.setLatestDraftVersionId(version.getId());
        graphPatch.setStatus(graph.getCurrentPublishedVersionId() == null ? "DRAFT" : "BUILDING");
        graphPatch.setUpdatedBy(userId);
        graphMapper.updateById(graphPatch);
        TaskRecord task = taskService.createProjectGraphBuildTask(projectId, userId, version.getId(), modelProfileId);
        auditService.record(userId, "PROJECT_GRAPH_BUILD_REQUEST", "PROJECT_GRAPH_VERSION",
                version.getId(), Map.of("projectId", projectId, "paperCount", selectedPaperIds.size(),
                        "buildType", buildType));
        return new ProjectGraphDtos.BuildResponse(graph.getId(), version.getId(), task.getId());
    }

    // ------------------------------------------------------------------ 任务执行

    public void execute(TaskRecord task) {
        Long versionId = task.getBusinessId();
        ProjectGraphVersion version = versionId == null ? null : versionMapper.selectById(versionId);
        if (version == null || (version.getDeleted() != null && version.getDeleted() != 0L)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "项目图谱版本不存在");
        }
        ProjectGraph graph = graphMapper.selectById(version.getGraphId());
        if (graph == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "项目图谱不存在");
        }
        Long userId = task.getUserId() == null ? task.getCreatedBy() : task.getUserId();
        try {
            EffectiveModelResolver.ResolvedModel model = modelResolver.resolveSnapshot(userId, task.getModelProfileId());
            String configJson = JsonUtils.toJson(Map.of(
                    "modelProfileId", model.profileId() == null ? "" : model.profileId(),
                    "modelName", model.modelName() == null ? "" : model.modelName(),
                    "promptVersion", "project-graph-v1",
                    "buildType", version.getBuildType()));
            ProjectGraphVersion patch = new ProjectGraphVersion();
            patch.setId(version.getId());
            patch.setBuildConfig(configJson);
            patch.setUpdatedBy(userId);
            versionMapper.updateById(patch);

            taskService.updateStage(task.getId(), "COLLECTING", 10);
            List<ProjectGraphVersionPaper> versionPapers = versionPaperMapper.selectList(
                    new LambdaQueryWrapper<ProjectGraphVersionPaper>()
                            .eq(ProjectGraphVersionPaper::getVersionId, version.getId()));
            List<PaperData> paperDataList = collect(versionPapers);
            if (paperDataList.isEmpty()) {
                throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "选定论文范围内没有可用的单篇正式图谱节点");
            }

            taskService.updateStage(task.getId(), "AGGREGATING", 30);
            Aggregation aggregation = aggregate(paperDataList);
            Map<String, AggNode> nodes = aggregation.nodes;
            List<RelationDraft> relations = aggregation.relations;
            List<MergeCandidateDraft> candidates = new ArrayList<>();

            taskService.updateStage(task.getId(), "RESOLVING", 45);
            boolean[] billed = {false};
            resolveEntities(model, userId, nodes, relations, candidates, billed);
            relations = dedupeRelations(relations, nodes);

            taskService.updateStage(task.getId(), "RELATING", 65);
            extractCrossPaperRelations(model, userId, version, nodes, relations, billed);

            taskService.updateStage(task.getId(), "VALIDATING", 80);
            List<RelationWithDraft> validRelations = validateRelations(nodes, relations);

            taskService.updateStage(task.getId(), "WRITING_GRAPH", 90);
            writeDraft(version, graph, userId, nodes, validRelations, candidates);
            syncNeo4j(version, graph, nodes, validRelations);

            ProjectGraphVersion done = new ProjectGraphVersion();
            done.setId(version.getId());
            done.setStatus(STATUS_DRAFT);
            done.setNodeCount(nodes.size());
            done.setRelationCount(validRelations.size());
            done.setSourcePaperCount(paperDataList.size());
            done.setErrorMessage(null);
            done.setUpdatedBy(userId);
            versionMapper.updateById(done);

            ProjectGraph graphPatch = new ProjectGraph();
            graphPatch.setId(graph.getId());
            graphPatch.setLatestDraftVersionId(version.getId());
            graphPatch.setStatus(graph.getCurrentPublishedVersionId() == null ? "DRAFT" : "PUBLISHED");
            graphPatch.setUpdatedBy(userId);
            graphMapper.updateById(graphPatch);
            taskService.updateStage(task.getId(), "COMPLETED", 100);
            taskService.markCompleted(task.getId(), 100);
            log.info("项目图谱构建完成 versionId={} nodes={} relations={} papers={}",
                    version.getId(), nodes.size(), validRelations.size(), paperDataList.size());
        } catch (RuntimeException ex) {
            markFailed(version, graph, ex.getMessage());
            throw ex;
        }
    }

    private void markFailed(ProjectGraphVersion version, ProjectGraph graph, String message) {
        ProjectGraphVersion patch = new ProjectGraphVersion();
        patch.setId(version.getId());
        patch.setStatus(STATUS_FAILED);
        patch.setErrorMessage(truncate(message, 500));
        versionMapper.updateById(patch);
        ProjectGraph graphPatch = new ProjectGraph();
        graphPatch.setId(graph.getId());
        graphPatch.setStatus(graph.getCurrentPublishedVersionId() == null ? "FAILED" : "PUBLISHED");
        graphMapper.updateById(graphPatch);
        neo4jWriter.deleteVersionSubgraph(version.getId());
    }

    // ------------------------------------------------------------------ 聚合

    private List<PaperData> collect(List<ProjectGraphVersionPaper> versionPapers) {
        List<PaperData> result = new ArrayList<>();
        for (ProjectGraphVersionPaper vp : versionPapers) {
            PaperGraphFormal formal = formalMapper.selectById(vp.getFormalId());
            if (formal == null || (formal.getDeleted() != null && formal.getDeleted() != 0L)) {
                continue;
            }
            List<PaperGraphFormalNode> nodes = formalNodeMapper.selectList(
                    new LambdaQueryWrapper<PaperGraphFormalNode>()
                            .eq(PaperGraphFormalNode::getFormalId, formal.getId())
                            .eq(PaperGraphFormalNode::getDeleted, 0L)
                            .orderByAsc(PaperGraphFormalNode::getSortOrder));
            if (nodes.isEmpty()) {
                continue;
            }
            List<PaperGraphFormalRelation> relations = formalRelationMapper.selectList(
                    new LambdaQueryWrapper<PaperGraphFormalRelation>()
                            .eq(PaperGraphFormalRelation::getFormalId, formal.getId())
                            .eq(PaperGraphFormalRelation::getDeleted, 0L));
            List<PaperGraphFormalEvidence> evidences = formalEvidenceMapper.selectList(
                    new LambdaQueryWrapper<PaperGraphFormalEvidence>()
                            .eq(PaperGraphFormalEvidence::getFormalId, formal.getId())
                            .eq(PaperGraphFormalEvidence::getDeleted, 0L));
            PaperData data = new PaperData();
            data.paperId = vp.getPaperId();
            data.formalId = formal.getId();
            data.nodes = nodes;
            data.relations = relations;
            for (PaperGraphFormalEvidence evidence : evidences) {
                if (evidence.getRelationId() != null) {
                    data.relationEvidence.computeIfAbsent(evidence.getRelationId(), k -> new ArrayList<>()).add(evidence);
                }
            }
            result.add(data);
        }
        return result;
    }

    private Aggregation aggregate(List<PaperData> paperDataList) {
        Map<String, AggNode> nodes = new LinkedHashMap<>();
        Map<Long, String> formalNodeToKey = new HashMap<>();
        Map<String, List<RelationDraft>> rawRelations = new LinkedHashMap<>();
        for (PaperData data : paperDataList) {
            for (PaperGraphFormalNode node : data.nodes) {
                String normalized = normalizeName(node.getTitle());
                if (normalized.isEmpty()) {
                    continue;
                }
                String nodeType = node.getKnowledgeType() == null ? "CONCEPT" : node.getKnowledgeType();
                String key = nodeKey(nodeType, normalized);
                AggNode agg = nodes.computeIfAbsent(key, k -> {
                    AggNode created = new AggNode();
                    created.key = k;
                    created.name = truncate(node.getTitle(), 255);
                    created.normalized = normalized;
                    created.nodeType = nodeType;
                    created.description = truncate(firstNonBlank(node.getSummary(), node.getContent()), 1000);
                    created.confidence = node.getConfidence();
                    return created;
                });
                String snippet = truncate(firstNonBlank(node.getSummary(), node.getContent(), node.getTitle()), 200);
                agg.sources.add(new NodeSrc(data.paperId, node.getId(), snippet));
                agg.paperIds.add(data.paperId);
                if (node.getTitle() != null && !node.getTitle().equals(agg.name)) {
                    agg.aliases.add(node.getTitle().trim());
                }
                formalNodeToKey.put(node.getId(), key);
            }
            for (PaperGraphFormalRelation relation : data.relations) {
                String sourceKey = formalNodeToKey.get(relation.getSourceNodeId());
                String targetKey = formalNodeToKey.get(relation.getTargetNodeId());
                if (sourceKey == null || targetKey == null) {
                    continue;
                }
                RelationDraft draft = new RelationDraft();
                draft.sourceKey = sourceKey;
                draft.targetKey = targetKey;
                draft.relationType = relation.getRelationType();
                draft.relationCategory = "HIERARCHY".equalsIgnoreCase(relation.getRelationKind())
                        ? "STRUCTURE" : "SEMANTIC";
                draft.sourceType = "INHERITED";
                draft.reviewStatus = "CONFIRMED";
                draft.description = truncate(relation.getDescription(), 1000);
                draft.confidence = relation.getConfidence();
                draft.paperId = data.paperId;
                draft.sourceFormalRelationId = relation.getId();
                List<PaperGraphFormalEvidence> evidences = data.relationEvidence.getOrDefault(relation.getId(), List.of());
                for (PaperGraphFormalEvidence evidence : evidences) {
                    RelationEvidenceDraft ev = new RelationEvidenceDraft();
                    ev.paperId = data.paperId;
                    ev.evidenceText = truncate(firstNonBlank(evidence.getEvidenceText(), evidence.getReasoning()), 1000);
                    ev.evidenceNature = evidence.getEvidenceNature();
                    ev.confidence = relation.getConfidence();
                    draft.evidences.add(ev);
                }
                rawRelations.computeIfAbsent(sourceKey + "|" + draft.relationType + "|" + targetKey,
                        k -> new ArrayList<>()).add(draft);
            }
        }
        List<RelationDraft> relations = new ArrayList<>();
        for (List<RelationDraft> same : rawRelations.values()) {
            relations.add(same.get(0));
        }
        Aggregation aggregation = new Aggregation();
        aggregation.nodes = nodes;
        aggregation.relations = relations;
        return aggregation;
    }

    // ------------------------------------------------------------------ AI 实体消歧

    private void resolveEntities(EffectiveModelResolver.ResolvedModel model, Long userId,
                                 Map<String, AggNode> nodes, List<RelationDraft> relations,
                                 List<MergeCandidateDraft> candidates, boolean[] billed) {
        List<AggNode> list = new ArrayList<>(nodes.values());
        List<EntityPair> pairs = new ArrayList<>();
        for (int i = 0; i < list.size() && pairs.size() < MAX_PAIRS; i++) {
            for (int j = i + 1; j < list.size() && pairs.size() < MAX_PAIRS; j++) {
                AggNode left = list.get(i);
                AggNode right = list.get(j);
                if (!left.nodeType.equals(right.nodeType)) {
                    continue;
                }
                BigDecimal similarity = similarity(left.normalized, right.normalized);
                if (similarity.compareTo(CANDIDATE_SIMILARITY) < 0 && !aliasOverlap(left, right)) {
                    continue;
                }
                EntityPair pair = new EntityPair();
                pair.left = left;
                pair.right = right;
                pair.similarity = similarity;
                pairs.add(pair);
            }
        }
        if (pairs.isEmpty()) {
            return;
        }
        List<Map<String, Object>> payload = new ArrayList<>();
        for (EntityPair pair : pairs) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("leftKey", pair.left.key);
            item.put("rightKey", pair.right.key);
            item.put("leftName", pair.left.name);
            item.put("rightName", pair.right.name);
            item.put("nodeType", pair.left.nodeType);
            item.put("leftAliases", pair.left.aliases);
            item.put("rightAliases", pair.right.aliases);
            item.put("leftDescription", truncate(pair.left.description, 200));
            item.put("rightDescription", truncate(pair.right.description, 200));
            item.put("leftPaperIds", pair.left.paperIds);
            item.put("rightPaperIds", pair.right.paperIds);
            payload.add(item);
        }
        String userPrompt = "候选实体对（JSON）：\n" + JsonUtils.toJson(payload);
        Map<String, Object> response = callJson(model, promptTemplates.projectGraphResolve(), userPrompt);
        if (billed[0] == false) {
            quotaService.consume(userId, "PROJECT_GRAPH_BUILD", 1, "AI 构建项目知识图谱");
            billed[0] = true;
        }
        Map<String, Map<String, Object>> decisionMap = new HashMap<>();
        for (Map<String, Object> decision : asMapList(response.get("decisions"))) {
            String leftKey = stringValue(decision.get("leftKey"));
            String rightKey = stringValue(decision.get("rightKey"));
            if (leftKey != null && rightKey != null) {
                decisionMap.put(leftKey + "|" + rightKey, decision);
                decisionMap.put(rightKey + "|" + leftKey, decision);
            }
        }
        Map<String, String> mergedInto = new HashMap<>();
        for (EntityPair pair : pairs) {
            Map<String, Object> decision = decisionMap.get(pair.left.key + "|" + pair.right.key);
            boolean sameEntity = decision != null && Boolean.TRUE.equals(decision.get("sameEntity"));
            BigDecimal confidence = decision == null ? BigDecimal.ZERO : toConfidence(decision.get("confidence"));
            String reason = decision == null ? null : stringValue(decision.get("reason"));
            if (sameEntity && confidence.compareTo(AUTO_MERGE_CONFIDENCE) >= 0) {
                mergeNode(nodes, pair.left.key, pair.right.key);
                mergedInto.put(pair.left.key, pair.right.key);
            } else if (sameEntity || pair.similarity.compareTo(BigDecimal.valueOf(0.7)) >= 0) {
                MergeCandidateDraft candidate = new MergeCandidateDraft();
                candidate.sourceKey = pair.left.key;
                candidate.targetKey = pair.right.key;
                candidate.similarity = confidence.compareTo(BigDecimal.ZERO) > 0 ? confidence : pair.similarity;
                candidate.reason = reason == null ? "名称/别名相似，待人工确认" : reason;
                candidates.add(candidate);
            }
        }
        if (!mergedInto.isEmpty()) {
            Map<String, String> roots = new HashMap<>();
            for (String key : mergedInto.keySet()) {
                roots.put(key, findRoot(mergedInto, key));
            }
            for (RelationDraft relation : relations) {
                relation.sourceKey = roots.getOrDefault(relation.sourceKey, relation.sourceKey);
                relation.targetKey = roots.getOrDefault(relation.targetKey, relation.targetKey);
            }
            candidates.removeIf(c -> !nodes.containsKey(c.sourceKey) || !nodes.containsKey(c.targetKey)
                    || c.sourceKey.equals(c.targetKey));
        }
    }

    private void mergeNode(Map<String, AggNode> nodes, String sourceKey, String targetKey) {
        if (sourceKey.equals(targetKey)) {
            return;
        }
        AggNode source = nodes.get(sourceKey);
        AggNode target = nodes.get(targetKey);
        if (source == null || target == null) {
            return;
        }
        target.sources.addAll(source.sources);
        target.paperIds.addAll(source.paperIds);
        target.aliases.add(source.name);
        target.aliases.addAll(source.aliases);
        if (target.description == null || target.description.isBlank()) {
            target.description = source.description;
        }
        if (source.confidence != null && (target.confidence == null
                || source.confidence.compareTo(target.confidence) > 0)) {
            target.confidence = source.confidence;
        }
        nodes.remove(sourceKey);
    }

    private String findRoot(Map<String, String> mergedInto, String key) {
        String current = key;
        int guard = 0;
        while (mergedInto.containsKey(current) && guard++ < 20) {
            current = mergedInto.get(current);
        }
        return current;
    }

    // ------------------------------------------------------------------ AI 跨论文关系

    private void extractCrossPaperRelations(EffectiveModelResolver.ResolvedModel model, Long userId,
                                            ProjectGraphVersion version, Map<String, AggNode> nodes,
                                            List<RelationDraft> relations, boolean[] billed) {
        List<AggNode> entities = new ArrayList<>(nodes.values());
        entities.sort(Comparator.comparingInt((AggNode n) -> n.sources.size()).reversed());
        if (entities.size() > MAX_ENTITY_FOR_RELATION) {
            entities = new ArrayList<>(entities.subList(0, MAX_ENTITY_FOR_RELATION));
        }
        if (entities.isEmpty()) {
            return;
        }
        List<Map<String, Object>> payload = new ArrayList<>();
        for (AggNode node : entities) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("key", node.key);
            item.put("name", node.name);
            item.put("nodeType", node.nodeType);
            item.put("description", truncate(node.description, 300));
            item.put("paperIds", node.paperIds);
            List<String> snippets = new ArrayList<>();
            for (NodeSrc source : node.sources) {
                if (source.snippet != null && snippets.size() < 2) {
                    snippets.add(source.snippet);
                }
            }
            item.put("snippets", snippets);
            payload.add(item);
        }
        String userPrompt = "项目实体清单（JSON）：\n" + JsonUtils.toJson(payload)
                + "\n允许的关系类型：SUPPORTS / USES / VERIFIES / SUPPORTS_CONCLUSION / IMPROVES / COMPARES";
        Map<String, Object> response = callJson(model, promptTemplates.projectGraphRelations(), userPrompt);
        if (billed[0] == false) {
            quotaService.consume(userId, "PROJECT_GRAPH_BUILD", 1, "AI 构建项目知识图谱");
            billed[0] = true;
        }
        Set<Long> validPaperIds = versionPaperMapper.selectList(new LambdaQueryWrapper<ProjectGraphVersionPaper>()
                        .eq(ProjectGraphVersionPaper::getVersionId, version.getId()))
                .stream().map(ProjectGraphVersionPaper::getPaperId).collect(java.util.stream.Collectors.toSet());
        for (Map<String, Object> item : asMapList(response.get("relations"))) {
            String sourceKey = stringValue(item.get("sourceKey"));
            String targetKey = stringValue(item.get("targetKey"));
            String rawType = stringValue(item.get("relationType"));
            String relationType = rawType == null ? null : KnowledgeRelationTypes.normalizeSemantic(rawType);
            if (sourceKey == null || targetKey == null || sourceKey.equals(targetKey) || relationType == null
                    || !nodes.containsKey(sourceKey) || !nodes.containsKey(targetKey)) {
                continue;
            }
            List<RelationEvidenceDraft> evidences = new ArrayList<>();
            for (Map<String, Object> ev : asMapList(item.get("evidence"))) {
                Long paperId = toLong(ev.get("paperId"));
                String evidenceText = trimToNull(ev.get("evidenceText"));
                if (paperId == null || !validPaperIds.contains(paperId) || evidenceText == null) {
                    continue;
                }
                RelationEvidenceDraft draft = new RelationEvidenceDraft();
                draft.paperId = paperId;
                draft.evidenceText = truncate(evidenceText, 1000);
                draft.evidenceNature = normalizeEvidenceNature(ev.get("evidenceNature"));
                draft.confidence = toConfidence(ev.get("confidence"));
                evidences.add(draft);
            }
            if (evidences.isEmpty()) {
                continue;
            }
            RelationDraft draft = new RelationDraft();
            draft.sourceKey = sourceKey;
            draft.targetKey = targetKey;
            draft.relationType = relationType;
            draft.relationCategory = "CROSS_PAPER";
            draft.sourceType = "AI_CROSS_PAPER";
            draft.reviewStatus = "PENDING";
            draft.description = truncate(stringValue(item.get("description")), 1000);
            draft.confidence = toConfidence(item.get("confidence"));
            draft.evidences.addAll(evidences);
            relations.add(draft);
        }
    }

    private List<RelationDraft> dedupeRelations(List<RelationDraft> relations, Map<String, AggNode> nodes) {
        Map<String, RelationDraft> unique = new LinkedHashMap<>();
        for (RelationDraft relation : relations) {
            if (!nodes.containsKey(relation.sourceKey) || !nodes.containsKey(relation.targetKey)
                    || relation.sourceKey.equals(relation.targetKey)) {
                continue;
            }
            String key = relation.sourceKey + "|" + relation.relationType + "|" + relation.targetKey;
            RelationDraft existing = unique.get(key);
            if (existing == null) {
                unique.put(key, relation);
            } else if ("AI_CROSS_PAPER".equals(relation.sourceType)) {
                existing.evidences.addAll(relation.evidences);
                if (existing.description == null || existing.description.isBlank()) {
                    existing.description = relation.description;
                }
            }
        }
        return new ArrayList<>(unique.values());
    }

    private List<RelationWithDraft> validateRelations(Map<String, AggNode> nodes, List<RelationDraft> drafts) {
        List<RelationWithDraft> result = new ArrayList<>();
        for (RelationDraft draft : drafts) {
            if (!nodes.containsKey(draft.sourceKey) || !nodes.containsKey(draft.targetKey)
                    || draft.sourceKey.equals(draft.targetKey)) {
                continue;
            }
            ProjectGraphRelation row = new ProjectGraphRelation();
            row.setRelationKey(relationKey(draft.sourceKey, draft.relationType, draft.targetKey));
            row.setRelationType(draft.relationType);
            row.setRelationCategory(draft.relationCategory);
            row.setSourceType(draft.sourceType);
            row.setReviewStatus(draft.reviewStatus);
            row.setDescription(truncate(draft.description, 1000));
            row.setConfidence(draft.confidence);
            result.add(new RelationWithDraft(row, draft));
        }
        return result;
    }

    // ------------------------------------------------------------------ 写入与 Neo4j

    private void writeDraft(ProjectGraphVersion version, ProjectGraph graph, Long userId,
                            Map<String, AggNode> nodes, List<RelationWithDraft> relations,
                            List<MergeCandidateDraft> candidates) {
        transactionTemplate.executeWithoutResult(status -> {
            clearVersionChildren(version.getId());
            Map<String, Long> nodeIdByKey = new LinkedHashMap<>();
            for (AggNode agg : nodes.values()) {
                ProjectGraphNode node = new ProjectGraphNode();
                node.setGraphId(graph.getId());
                node.setVersionId(version.getId());
                node.setProjectId(version.getProjectId());
                node.setNodeKey(agg.key);
                node.setName(truncate(agg.name, 255));
                node.setNormalizedName(truncate(agg.normalized, 255));
                node.setAliases(agg.aliases.isEmpty() ? null : JsonUtils.toJson(new ArrayList<>(agg.aliases)));
                node.setNodeType(agg.nodeType);
                node.setDescription(truncate(agg.description, 1000));
                node.setConfidence(agg.confidence);
                node.setReviewStatus("PENDING");
                node.setCreatedBy(userId);
                node.setUpdatedBy(userId);
                nodeMapper.insert(node);
                nodeIdByKey.put(agg.key, node.getId());
                for (NodeSrc source : agg.sources) {
                    ProjectGraphNodeSource src = new ProjectGraphNodeSource();
                    src.setNodeId(node.getId());
                    src.setVersionId(version.getId());
                    src.setPaperId(source.paperId);
                    src.setSourceFormalNodeId(source.formalNodeId);
                    nodeSourceMapper.insert(src);
                }
            }
            for (RelationWithDraft withDraft : relations) {
                ProjectGraphRelation relation = withDraft.row();
                RelationDraft draft = withDraft.draft();
                Long sourceId = nodeIdByKey.get(draft.sourceKey);
                Long targetId = nodeIdByKey.get(draft.targetKey);
                if (sourceId == null || targetId == null) {
                    continue;
                }
                relation.setGraphId(graph.getId());
                relation.setVersionId(version.getId());
                relation.setProjectId(version.getProjectId());
                relation.setSourceNodeId(sourceId);
                relation.setTargetNodeId(targetId);
                relation.setCreatedBy(userId);
                relation.setUpdatedBy(userId);
                relationMapper.insert(relation);
                for (RelationEvidenceDraft ev : draft.evidences) {
                    ProjectGraphRelationSource src = new ProjectGraphRelationSource();
                    src.setRelationId(relation.getId());
                    src.setVersionId(version.getId());
                    src.setPaperId(ev.paperId);
                    src.setSourceFormalRelationId(draft.sourceFormalRelationId);
                    src.setEvidenceText(truncate(ev.evidenceText, 2000));
                    src.setEvidenceNature(ev.evidenceNature);
                    src.setConfidence(ev.confidence);
                    relationSourceMapper.insert(src);
                }
            }
            for (MergeCandidateDraft candidate : candidates) {
                Long sourceId = nodeIdByKey.get(candidate.sourceKey);
                Long targetId = nodeIdByKey.get(candidate.targetKey);
                if (sourceId == null || targetId == null || sourceId.equals(targetId)) {
                    continue;
                }
                ProjectGraphMergeCandidate row = new ProjectGraphMergeCandidate();
                row.setGraphId(graph.getId());
                row.setVersionId(version.getId());
                row.setSourceNodeId(sourceId);
                row.setTargetNodeId(targetId);
                row.setSimilarity(candidate.similarity);
                row.setReason(truncate(candidate.reason, 1000));
                row.setStatus("PENDING");
                mergeCandidateMapper.insert(row);
            }
        });
    }

    private void clearVersionChildren(Long versionId) {
        List<ProjectGraphNode> oldNodes = nodeMapper.selectList(new LambdaQueryWrapper<ProjectGraphNode>()
                .eq(ProjectGraphNode::getVersionId, versionId));
        for (ProjectGraphNode node : oldNodes) {
            nodeSourceMapper.delete(new LambdaQueryWrapper<ProjectGraphNodeSource>()
                    .eq(ProjectGraphNodeSource::getNodeId, node.getId()));
        }
        List<ProjectGraphRelation> oldRelations = relationMapper.selectList(new LambdaQueryWrapper<ProjectGraphRelation>()
                .eq(ProjectGraphRelation::getVersionId, versionId));
        for (ProjectGraphRelation relation : oldRelations) {
            relationSourceMapper.delete(new LambdaQueryWrapper<ProjectGraphRelationSource>()
                    .eq(ProjectGraphRelationSource::getRelationId, relation.getId()));
        }
        nodeMapper.delete(new LambdaQueryWrapper<ProjectGraphNode>().eq(ProjectGraphNode::getVersionId, versionId));
        relationMapper.delete(new LambdaQueryWrapper<ProjectGraphRelation>().eq(ProjectGraphRelation::getVersionId, versionId));
        mergeCandidateMapper.delete(new LambdaQueryWrapper<ProjectGraphMergeCandidate>()
                .eq(ProjectGraphMergeCandidate::getVersionId, versionId));
    }

    private void syncNeo4j(ProjectGraphVersion version, ProjectGraph graph, Map<String, AggNode> nodes,
                           List<RelationWithDraft> relations) {
        if (!neo4jWriter.isAvailable()) {
            return;
        }
        List<Map<String, Object>> nodePayload = new ArrayList<>();
        for (Map.Entry<String, AggNode> entry : nodes.entrySet()) {
            AggNode agg = entry.getValue();
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("mysqlId", nodeIdByKey(version.getId(), entry.getKey()));
            item.put("name", agg.name);
            item.put("nodeType", agg.nodeType);
            item.put("reviewStatus", "PENDING");
            nodePayload.add(item);
        }
        Map<Long, String> keyByNodeId = new HashMap<>();
        for (ProjectGraphNode node : nodeMapper.selectList(new LambdaQueryWrapper<ProjectGraphNode>()
                .eq(ProjectGraphNode::getVersionId, version.getId()))) {
            keyByNodeId.put(node.getId(), node.getNodeKey());
        }
        List<Map<String, Object>> relationPayload = new ArrayList<>();
        for (RelationWithDraft withDraft : relations) {
            ProjectGraphRelation relation = withDraft.row();
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("mysqlId", relation.getId());
            item.put("sourceId", relation.getSourceNodeId());
            item.put("targetId", relation.getTargetNodeId());
            item.put("relationType", relation.getRelationType());
            item.put("relationCategory", relation.getRelationCategory());
            item.put("sourceType", relation.getSourceType());
            item.put("confidence", relation.getConfidence() == null ? null : relation.getConfidence().doubleValue());
            relationPayload.add(item);
        }
        nodePayload.removeIf(item -> item.get("mysqlId") == null);
        boolean written = neo4jWriter.replaceVersionSubgraph(version.getId(), graph.getId(),
                version.getProjectId(), nodePayload, relationPayload);
        if (written && !neo4jWriter.verifyCounts(version.getId(), nodePayload.size(), relationPayload.size())) {
            throw new BusinessException(ResultCode.INTERNAL_ERROR, "Neo4j 项目图谱版本子图校验失败");
        }
    }

    private Long nodeIdByKey(Long versionId, String nodeKey) {
        ProjectGraphNode node = nodeMapper.selectOne(new LambdaQueryWrapper<ProjectGraphNode>()
                .eq(ProjectGraphNode::getVersionId, versionId)
                .eq(ProjectGraphNode::getNodeKey, nodeKey)
                .last("LIMIT 1"));
        return node == null ? null : node.getId();
    }

    // ------------------------------------------------------------------ 通用工具

    private Map<String, Object> callJson(EffectiveModelResolver.ResolvedModel model, String systemPrompt,
                                         String userPrompt) {
        String raw = model.client().complete(systemPrompt, userPrompt);
        Map<String, Object> parsed = parseJsonObject(raw);
        if (parsed == null) {
            raw = model.client().complete(systemPrompt, userPrompt);
            parsed = parseJsonObject(raw);
        }
        if (parsed == null) {
            throw new BusinessException(ResultCode.MODEL_CALL_FAILED, "项目图谱模型输出解析失败");
        }
        return parsed;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parseJsonObject(String raw) {
        if (raw == null) {
            return null;
        }
        int start = raw.indexOf('{');
        int end = raw.lastIndexOf('}');
        if (start < 0 || end <= start) {
            return null;
        }
        try {
            return JsonUtils.fromJson(raw.substring(start, end + 1), Map.class);
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private String normalizeName(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.trim().toLowerCase(Locale.ROOT)
                .replaceAll("[\\s\\-_/\\\\（）()【】\\[\\]·.。,，:：;；\"'“”]+", "");
    }

    private String nodeKey(String type, String normalized) {
        String raw = type + ":" + normalized;
        if (raw.length() <= 64) {
            return raw;
        }
        return type + ":" + Integer.toHexString(raw.hashCode()) + ":" + normalized.substring(0, 24);
    }

    private String relationKey(String sourceKey, String type, String targetKey) {
        String raw = sourceKey + ">" + type + ">" + targetKey;
        if (raw.length() <= 128) {
            return raw;
        }
        return sourceKey.substring(0, Math.min(30, sourceKey.length())) + ">" + type + ">"
                + targetKey.substring(0, Math.min(30, targetKey.length())) + "#" + Integer.toHexString(raw.hashCode());
    }

    private boolean aliasOverlap(AggNode left, AggNode right) {
        Set<String> leftNames = new HashSet<>();
        leftNames.add(left.normalized);
        for (String alias : left.aliases) {
            leftNames.add(normalizeName(alias));
        }
        if (leftNames.contains(right.normalized)) {
            return true;
        }
        for (String alias : right.aliases) {
            if (leftNames.contains(normalizeName(alias))) {
                return true;
            }
        }
        return false;
    }

    /** 简单字符二元组相似度（0-1），用于候选召回 */
    private BigDecimal similarity(String left, String right) {
        if (left == null || right == null || left.isEmpty() || right.isEmpty()) {
            return BigDecimal.ZERO;
        }
        if (left.equals(right)) {
            return BigDecimal.ONE;
        }
        if (left.contains(right) || right.contains(left)) {
            return BigDecimal.valueOf(0.8);
        }
        Set<String> leftBigrams = bigrams(left);
        Set<String> rightBigrams = bigrams(right);
        long intersection = leftBigrams.stream().filter(rightBigrams::contains).count();
        long union = leftBigrams.size() + rightBigrams.size() - intersection;
        if (union == 0) {
            return BigDecimal.ZERO;
        }
        return BigDecimal.valueOf((double) intersection / union).setScale(3, RoundingMode.HALF_UP);
    }

    private Set<String> bigrams(String text) {
        Set<String> result = new HashSet<>();
        for (int i = 0; i < text.length() - 1; i++) {
            result.add(text.substring(i, i + 2));
        }
        if (text.length() == 1) {
            result.add(text);
        }
        return result;
    }

    private Map<String, Object> asMap(Object value) {
        if (!(value instanceof Map<?, ?> raw)) {
            return null;
        }
        Map<String, Object> result = new LinkedHashMap<>();
        raw.forEach((key, item) -> result.put(String.valueOf(key), item));
        return result;
    }

    private List<Map<String, Object>> asMapList(Object value) {
        if (!(value instanceof List<?> list)) {
            return List.of();
        }
        List<Map<String, Object>> result = new ArrayList<>();
        for (Object item : list) {
            Map<String, Object> map = asMap(item);
            if (map != null) {
                result.add(map);
            }
        }
        return result;
    }

    private String stringValue(Object value) {
        if (value == null) {
            return null;
        }
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? null : text;
    }

    private String trimToNull(Object value) {
        return stringValue(value);
    }

    private String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    private String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() > max ? value.substring(0, max) : value;
    }

    private BigDecimal toConfidence(Object value) {
        if (value instanceof Number number) {
            return BigDecimal.valueOf(number.doubleValue()).setScale(3, RoundingMode.HALF_UP);
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return BigDecimal.valueOf(Double.parseDouble(text.trim())).setScale(3, RoundingMode.HALF_UP);
            } catch (NumberFormatException ignored) {
                return BigDecimal.ZERO;
            }
        }
        return BigDecimal.ZERO;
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

    private String normalizeEvidenceNature(Object raw) {
        String text = raw == null ? null : String.valueOf(raw).trim().toUpperCase(Locale.ROOT);
        if ("DIRECT".equals(text) || "EXPLICIT".equals(text)) {
            return "DIRECT";
        }
        if ("INFERRED".equals(text)) {
            return "INFERRED";
        }
        return "DIRECT";
    }

    // ---- 内部数据结构 ----

    private static class PaperData {
        Long paperId;
        Long formalId;
        List<PaperGraphFormalNode> nodes = new ArrayList<>();
        List<PaperGraphFormalRelation> relations = new ArrayList<>();
        Map<Long, List<PaperGraphFormalEvidence>> relationEvidence = new HashMap<>();
    }

    private static class Aggregation {
        Map<String, AggNode> nodes = new LinkedHashMap<>();
        List<RelationDraft> relations = new ArrayList<>();
    }

    private static class AggNode {
        String key;
        String name;
        String normalized;
        String nodeType;
        String description;
        BigDecimal confidence;
        Set<String> aliases = new LinkedHashSet<>();
        Set<Long> paperIds = new LinkedHashSet<>();
        List<NodeSrc> sources = new ArrayList<>();
    }

    private record NodeSrc(Long paperId, Long formalNodeId, String snippet) {
    }

    private static class EntityPair {
        AggNode left;
        AggNode right;
        BigDecimal similarity;
    }

    private static class RelationDraft {
        String sourceKey;
        String targetKey;
        String relationType;
        String relationCategory;
        String sourceType;
        String reviewStatus;
        String description;
        BigDecimal confidence;
        Long paperId;
        Long sourceFormalRelationId;
        List<RelationEvidenceDraft> evidences = new ArrayList<>();
    }

    private static class RelationEvidenceDraft {
        Long paperId;
        String evidenceText;
        String evidenceNature;
        BigDecimal confidence;
    }

    private static class MergeCandidateDraft {
        String sourceKey;
        String targetKey;
        BigDecimal similarity;
        String reason;
    }

    private record RelationWithDraft(ProjectGraphRelation row, RelationDraft draft) {
    }
}
