package com.researchos.papergraph.mainline;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.researchos.audit.AuditService;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.common.util.JsonUtils;
import com.researchos.literature.Paper;
import com.researchos.literature.PaperService;
import com.researchos.model.EffectiveModelResolver;
import com.researchos.model.PromptTemplates;
import com.researchos.observability.ModelCallContext;
import com.researchos.papergraph.PaperGraphChangeLog;
import com.researchos.papergraph.PaperGraphContextBuilder;
import com.researchos.papergraph.PaperGraphContextBuilder.PaperContext;
import com.researchos.papergraph.PaperGraphContextBuilder.Segment;
import com.researchos.papergraph.PaperGraphFormal;
import com.researchos.papergraph.PaperGraphFormalEvidence;
import com.researchos.papergraph.PaperGraphFormalNode;
import com.researchos.papergraph.PaperGraphFormalRelation;
import com.researchos.papergraph.PaperGraphSchema;
import com.researchos.papergraph.PaperGraphValidation;
import com.researchos.papergraph.PaperGraphValidation.ChunkRef;
import com.researchos.papergraph.PaperGraphValidation.EvidenceMatch;
import com.researchos.papergraph.PaperGraphValidation.PageRef;
import com.researchos.papergraph.mainline.dto.PaperMainlineDetailResponse;
import com.researchos.papergraph.mainline.dto.PaperMainlineDetailResponse.EdgeItem;
import com.researchos.papergraph.mainline.dto.PaperMainlineDetailResponse.EvidenceItem;
import com.researchos.papergraph.mainline.dto.PaperMainlineDetailResponse.NodeItem;
import com.researchos.papergraph.mainline.dto.PaperMainlineEdgeRequest;
import com.researchos.papergraph.mainline.dto.PaperMainlineNodeRequest;
import com.researchos.papergraph.mainline.dto.PaperMainlineVersionItem;
import com.researchos.papergraph.mainline.mapper.PaperMainlineEdgeMapper;
import com.researchos.papergraph.mainline.mapper.PaperMainlineEvidenceMapper;
import com.researchos.papergraph.mainline.mapper.PaperMainlineMapper;
import com.researchos.papergraph.mainline.mapper.PaperMainlineNodeMapper;
import com.researchos.papergraph.mapper.PaperGraphChangeLogMapper;
import com.researchos.papergraph.mapper.PaperGraphFormalEvidenceMapper;
import com.researchos.papergraph.mapper.PaperGraphFormalMapper;
import com.researchos.papergraph.mapper.PaperGraphFormalNodeMapper;
import com.researchos.papergraph.mapper.PaperGraphFormalRelationMapper;
import com.researchos.project.ProjectAccessGuard;
import com.researchos.quota.QuotaService;
import com.researchos.task.TaskRecord;
import com.researchos.task.TaskService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 单篇论文研究主线流程图：固定五阶段框架 + AI 动态扩展。
 *
 * <p>生成策略：用户主动点击后才调用 AI；优先读取现有正式图谱节点、关系与证据，
 * 仅在关键阶段缺失时补充读取论文原文；生成结果独立保存为新版本，不修改层级图谱。
 * 节点引用现有正式图谱节点与证据 ID，不重复创建知识节点或证据系统。</p>
 */
@Service
public class PaperMainlineService {

    private static final Logger log = LoggerFactory.getLogger(PaperMainlineService.class);

    public static final String TASK_TYPE = "PAPER_MAINLINE";

    public static final String STATUS_GENERATING = "GENERATING";
    public static final String STATUS_READY = "READY";
    public static final String STATUS_FAILED = "FAILED";
    public static final String STATUS_ARCHIVED = "ARCHIVED";

    public static final String STAGE_PROBLEM = "PROBLEM";
    public static final String STAGE_METHOD = "METHOD";
    public static final String STAGE_EXPERIMENT_DESIGN = "EXPERIMENT_DESIGN";
    public static final String STAGE_RESULT = "RESULT";
    public static final String STAGE_CONCLUSION = "CONCLUSION";
    private static final List<String> STAGES = List.of(
            STAGE_PROBLEM, STAGE_METHOD, STAGE_EXPERIMENT_DESIGN, STAGE_RESULT, STAGE_CONCLUSION);

    public static final String MARK_EXISTING = "EXISTING";
    public static final String MARK_IMPROVED = "IMPROVED";
    public static final String MARK_INNOVATIVE = "INNOVATIVE";
    public static final String MARK_COMBINED = "COMBINED";
    public static final String MARK_UNCONFIRMED = "UNCONFIRMED";
    private static final Set<String> METHOD_MARKS = Set.of(
            MARK_EXISTING, MARK_IMPROVED, MARK_INNOVATIVE, MARK_COMBINED, MARK_UNCONFIRMED);

    public static final String EDGE_FLOW = "FLOW";
    public static final String EDGE_BRANCH = "BRANCH";
    public static final String EDGE_MERGE = "MERGE";
    public static final String EDGE_VERIFY = "VERIFY";
    private static final Set<String> EDGE_TYPES = Set.of(EDGE_FLOW, EDGE_BRANCH, EDGE_MERGE, EDGE_VERIFY);

    private static final int MAX_SUPPLEMENT_CHARS = 24000;
    private static final int SUMMARY_MAX = 1000;
    private static final int CONTENT_MAX = 4000;
    private static final int TITLE_MAX = 255;
    private static final int REASON_MAX = 1000;

    private final ProjectAccessGuard accessGuard;
    private final PaperService paperService;
    private final PaperGraphContextBuilder contextBuilder;
    private final PromptTemplates promptTemplates;
    private final EffectiveModelResolver modelResolver;
    private final TaskService taskService;
    private final QuotaService quotaService;
    private final AuditService auditService;
    private final PaperMainlineMapper mainlineMapper;
    private final PaperMainlineNodeMapper nodeMapper;
    private final PaperMainlineEdgeMapper edgeMapper;
    private final PaperMainlineEvidenceMapper evidenceMapper;
    private final PaperGraphFormalMapper formalMapper;
    private final PaperGraphFormalNodeMapper formalNodeMapper;
    private final PaperGraphFormalRelationMapper formalRelationMapper;
    private final PaperGraphFormalEvidenceMapper formalEvidenceMapper;
    private final PaperGraphChangeLogMapper changeLogMapper;
    private final TransactionTemplate transactionTemplate;

    public PaperMainlineService(ProjectAccessGuard accessGuard, PaperService paperService,
                                PaperGraphContextBuilder contextBuilder, PromptTemplates promptTemplates,
                                EffectiveModelResolver modelResolver, TaskService taskService,
                                QuotaService quotaService, AuditService auditService,
                                PaperMainlineMapper mainlineMapper, PaperMainlineNodeMapper nodeMapper,
                                PaperMainlineEdgeMapper edgeMapper,
                                PaperMainlineEvidenceMapper evidenceMapper,
                                PaperGraphFormalMapper formalMapper,
                                PaperGraphFormalNodeMapper formalNodeMapper,
                                PaperGraphFormalRelationMapper formalRelationMapper,
                                PaperGraphFormalEvidenceMapper formalEvidenceMapper,
                                PaperGraphChangeLogMapper changeLogMapper,
                                PlatformTransactionManager transactionManager) {
        this.accessGuard = accessGuard;
        this.paperService = paperService;
        this.contextBuilder = contextBuilder;
        this.promptTemplates = promptTemplates;
        this.modelResolver = modelResolver;
        this.taskService = taskService;
        this.quotaService = quotaService;
        this.auditService = auditService;
        this.mainlineMapper = mainlineMapper;
        this.nodeMapper = nodeMapper;
        this.edgeMapper = edgeMapper;
        this.evidenceMapper = evidenceMapper;
        this.formalMapper = formalMapper;
        this.formalNodeMapper = formalNodeMapper;
        this.formalRelationMapper = formalRelationMapper;
        this.formalEvidenceMapper = formalEvidenceMapper;
        this.changeLogMapper = changeLogMapper;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    // ------------------------------------------------------------------ 按需生成入口

    /** 发起研究主线生成任务：仅用户主动点击触发；必须已有正式图谱。 */
    public TaskRecord requestGeneration(Long projectId, Long paperId, Long userId, String roleCode) {
        accessGuard.require(projectId, userId, roleCode);
        paperService.requireAccessible(paperId, userId, roleCode);
        PaperGraphFormal formal = findFormal(projectId, paperId);
        if (formal == null) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                    "请先审核通过层级图谱并生成正式图谱，再生成研究主线");
        }
        Long modelProfileId = modelResolver.resolveProfileId(userId, null, projectId, null);
        return taskService.createMainlineTask(projectId, userId, paperId, modelProfileId);
    }

    /** 生成任务执行：读取现有图谱为主，按需补充论文原文，结构校验后保存为新版本。 */
    public void execute(TaskRecord task) {
        Long projectId = task.getProjectId();
        Long paperId = task.getBusinessId();
        Long userId = task.getUserId() == null ? task.getCreatedBy() : task.getUserId();
        if (projectId == null || paperId == null) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "研究主线任务缺少项目或文献");
        }
        PaperContext context = contextBuilder.build(paperId);
        if (context == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "目标论文不存在或已删除");
        }
        PaperGraphFormal formal = findFormal(projectId, paperId);
        if (formal == null) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "正式图谱不存在，无法生成研究主线");
        }
        List<PaperGraphFormalNode> formalNodes = formalNodes(formal.getId());
        List<PaperGraphFormalRelation> formalRelations = formalRelations(formal.getId());
        List<PaperGraphFormalEvidence> formalEvidences = formalEvidence(formal.getId());
        EffectiveModelResolver.ResolvedModel model =
                modelResolver.resolveSnapshot(userId, task.getModelProfileId());
        PaperMainline mainline = loadOrCreateMainline(task, formal, model, userId);
        mainlineMapper.update(null, new LambdaUpdateWrapper<PaperMainline>()
                .eq(PaperMainline::getId, mainline.getId())
                .set(PaperMainline::getStatus, STATUS_GENERATING)
                .set(PaperMainline::getErrorMessage, null));

        ModelCallContext.open(userId, null, task.getId(), TASK_TYPE);
        try {
            taskService.updateProgress(task.getId(), 30);
            List<Map<String, Object>> issues = new ArrayList<>();
            List<String> missingStages = missingStages(formalNodes);
            String userPrompt = buildPrompt(context, formal, formalNodes, formalRelations,
                    formalEvidences, missingStages);
            Map<String, Object> response = callJson(model, promptTemplates.paperMainline(), userPrompt,
                    "研究主线生成");
            if (response == null) {
                throw new BusinessException(ResultCode.MODEL_CALL_FAILED, "模型未返回有效的研究主线结果");
            }
            taskService.updateProgress(task.getId(), 65);

            Map<Long, PaperGraphFormalNode> formalNodeMap = new LinkedHashMap<>();
            for (PaperGraphFormalNode node : formalNodes) {
                formalNodeMap.put(node.getId(), node);
            }
            Map<Long, PaperGraphFormalRelation> formalRelationMap = new LinkedHashMap<>();
            for (PaperGraphFormalRelation relation : formalRelations) {
                formalRelationMap.put(relation.getId(), relation);
            }
            Map<Long, PaperGraphFormalEvidence> formalEvidenceMap = new LinkedHashMap<>();
            Map<Long, List<PaperGraphFormalEvidence>> nodeEvidences = new LinkedHashMap<>();
            Map<Long, List<PaperGraphFormalEvidence>> relationEvidences = new LinkedHashMap<>();
            for (PaperGraphFormalEvidence evidence : formalEvidences) {
                formalEvidenceMap.put(evidence.getId(), evidence);
                if (evidence.getNodeId() != null) {
                    nodeEvidences.computeIfAbsent(evidence.getNodeId(), key -> new ArrayList<>()).add(evidence);
                }
                if (evidence.getRelationId() != null) {
                    relationEvidences.computeIfAbsent(evidence.getRelationId(), key -> new ArrayList<>()).add(evidence);
                }
            }
            List<ChunkRef> chunkRefs = context.chunkRefs();
            List<PageRef> pageRefs = context.pageRefs();

            List<NodePlan> nodePlans = parseNodes(response, formalNodeMap, formalEvidenceMap,
                    nodeEvidences, chunkRefs, pageRefs, issues);
            if (nodePlans.isEmpty()) {
                throw new BusinessException(ResultCode.MODEL_CALL_FAILED,
                        "模型未输出可用的研究主线节点，请检查论文图谱内容后重试");
            }
            List<EdgeKeyPlan> edgePlans = parseEdges(response, nodePlans, formalRelationMap,
                    relationEvidences, formalEvidenceMap, chunkRefs, pageRefs, issues);

            // 论文缺少某阶段时保留为空并记录问题，不编造节点
            Set<String> producedStages = new HashSet<>();
            for (NodePlan plan : nodePlans) {
                producedStages.add(plan.stage);
            }
            Map<String, Object> validationReport = new LinkedHashMap<>();
            validationReport.put("missingStages", missingStages);
            validationReport.put("supplementedFromPaper", !missingStages.isEmpty());
            validationReport.put("producedStages", new ArrayList<>(producedStages));
            validationReport.put("nodeCount", nodePlans.size());
            validationReport.put("edgeCount", edgePlans.size());
            validationReport.put("issues", issues);
            boolean clean = nodePlans.stream().noneMatch(node -> node.needsConfirmation)
                    && edgePlans.stream().noneMatch(edge -> edge.needsConfirmation);
            validationReport.put("valid", clean);
            validationReport.put("summary", issues.isEmpty()
                    ? "研究主线结构校验通过" : "研究主线已生成，存在 " + issues.size() + " 项需人工确认的问题");

            int[] evidenceCount = new int[]{0};
            transactionTemplate.execute(tx -> {
                persistMainline(mainline, nodePlans, edgePlans, validationReport, userId, evidenceCount);
                quotaService.consume(userId, "PAPER_MAINLINE", 1, "AI 生成单篇论文研究主线");
                return null;
            });

            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("mainlineId", mainline.getId());
            detail.put("versionNo", mainline.getVersionNo());
            detail.put("paperId", paperId);
            detail.put("nodeCount", nodePlans.size());
            detail.put("edgeCount", edgePlans.size());
            detail.put("evidenceCount", evidenceCount[0]);
            auditService.record(userId, "PAPER_MAINLINE_GENERATE", "PROJECT", projectId, detail);
            log.info("研究主线生成完成 taskId={} mainlineId={} paperId={} nodes={} edges={}",
                    task.getId(), mainline.getId(), paperId, nodePlans.size(), edgePlans.size());
        } catch (RuntimeException ex) {
            markFailed(mainline, ex.getMessage(), userId);
            throw ex;
        } finally {
            ModelCallContext.clear();
        }
    }

    // ------------------------------------------------------------------ 查询与版本

    /** 当前论文研究主线详情：优先当前生效版本；尚未生成返回 null。 */
    public PaperMainlineDetailResponse detail(Long projectId, Long paperId, Long userId, String roleCode) {
        accessGuard.require(projectId, userId, roleCode);
        paperService.requireAccessible(paperId, userId, roleCode);
        List<PaperMainline> versions = allVersions(projectId, paperId);
        if (versions.isEmpty()) {
            return null;
        }
        PaperMainline latest = versions.get(0);
        PaperMainline current;
        if (STATUS_GENERATING.equals(latest.getStatus())) {
            current = latest;
        } else if (STATUS_FAILED.equals(latest.getStatus())) {
            // 最新一次生成失败时展示失败原因；若用户已恢复旧版本（恢复时间晚于失败记录创建时间），则展示恢复后的版本
            PaperMainline restored = null;
            for (PaperMainline item : versions) {
                if (STATUS_READY.equals(item.getStatus()) && item.getUpdatedAt() != null
                        && latest.getCreatedAt() != null
                        && item.getUpdatedAt().isAfter(latest.getCreatedAt())) {
                    restored = item;
                    break;
                }
            }
            current = restored != null ? restored : latest;
        } else {
            current = null;
            for (PaperMainline item : versions) {
                if (STATUS_READY.equals(item.getStatus())) {
                    current = item;
                    break;
                }
            }
            if (current == null) {
                current = latest;
            }
        }
        return buildDetail(current, versions, findFormal(projectId, paperId));
    }

    public List<PaperMainlineVersionItem> versions(Long projectId, Long paperId, Long userId, String roleCode) {
        accessGuard.require(projectId, userId, roleCode);
        paperService.requireAccessible(paperId, userId, roleCode);
        List<PaperMainlineVersionItem> items = new ArrayList<>();
        for (PaperMainline row : allVersions(projectId, paperId)) {
            items.add(toVersionItem(row));
        }
        return items;
    }

    /** 恢复旧版本：将目标版本设为当前生效版本，其余版本归档，不覆盖任何历史版本内容。 */
    public PaperMainlineDetailResponse restoreVersion(Long projectId, Long paperId, Long versionId,
                                                     Long userId, String roleCode) {
        accessGuard.require(projectId, userId, roleCode);
        paperService.requireAccessible(paperId, userId, roleCode);
        PaperMainline target = requireMainline(projectId, paperId, versionId);
        if (!STATUS_READY.equals(target.getStatus()) && !STATUS_ARCHIVED.equals(target.getStatus())) {
            throw new BusinessException(ResultCode.STATE_CONFLICT, "仅已生成的研究主线版本可以恢复");
        }
        List<PaperMainline> versions = allVersions(projectId, paperId);
        transactionTemplate.execute(tx -> {
            for (PaperMainline row : versions) {
                if (Objects.equals(row.getId(), target.getId())) {
                    mainlineMapper.update(null, new LambdaUpdateWrapper<PaperMainline>()
                            .eq(PaperMainline::getId, row.getId())
                            .set(PaperMainline::getStatus, STATUS_READY)
                            .set(PaperMainline::getUpdatedBy, userId));
                } else if (STATUS_READY.equals(row.getStatus())) {
                    mainlineMapper.update(null, new LambdaUpdateWrapper<PaperMainline>()
                            .eq(PaperMainline::getId, row.getId())
                            .set(PaperMainline::getStatus, STATUS_ARCHIVED)
                            .set(PaperMainline::getUpdatedBy, userId));
                }
            }
            logChange(target, "GRAPH", target.getId(), "RESTORE",
                    "恢复研究主线版本 v" + target.getVersionNo(), null,
                    Map.of("mainlineId", target.getId(), "versionNo", target.getVersionNo()), userId);
            return null;
        });
        return detail(projectId, paperId, userId, roleCode);
    }

    // ------------------------------------------------------------------ 节点编辑

    public PaperMainlineDetailResponse createNode(Long projectId, Long mainlineId,
                                                  PaperMainlineNodeRequest request,
                                                  Long userId, String roleCode) {
        PaperMainline mainline = requireEditableMainline(projectId, mainlineId, userId, roleCode);
        String stage = normalizeStage(request == null ? null : request.stage());
        if (stage == null) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "请选择合法的研究阶段");
        }
        String title = trimToNull(request.title());
        if (title == null) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "节点标题不能为空");
        }
        PaperMainlineNode entity = new PaperMainlineNode();
        entity.setMainlineId(mainline.getId());
        entity.setProjectId(mainline.getProjectId());
        entity.setPaperId(mainline.getPaperId());
        entity.setStage(stage);
        entity.setTitle(truncate(title, TITLE_MAX));
        entity.setSummary(truncate(trimToNull(request.summary()), SUMMARY_MAX));
        entity.setContent(truncate(trimToNull(request.content()), CONTENT_MAX));
        entity.setMethodMark(normalizeMethodMark(request.methodMark(), stage));
        entity.setMethodMarkReason(truncate(trimToNull(request.methodMarkReason()), REASON_MAX));
        entity.setOriginFormalNodeId(validOriginFormalNode(request.originFormalNodeId()));
        entity.setNeedsConfirmation(isTrue(request.needsConfirmation()) ? 1 : 0);
        entity.setSortOrder(request.sortOrder() != null
                ? request.sortOrder() : nextNodeSortOrder(mainline.getId(), stage));
        entity.setCreatedBy(userId);
        entity.setUpdatedBy(userId);
        nodeMapper.insert(entity);
        touchMainline(mainline, userId);
        logChange(mainline, "NODE", entity.getId(), "CREATE", "新增研究主线节点「" + entity.getTitle() + "」",
                null, nodeState(entity), userId);
        return buildDetail(mainline, allVersions(mainline.getProjectId(), mainline.getPaperId()),
                findFormal(mainline.getProjectId(), mainline.getPaperId()));
    }

    public PaperMainlineDetailResponse updateNode(Long projectId, Long mainlineId, Long nodeId,
                                                  PaperMainlineNodeRequest request,
                                                  Long userId, String roleCode) {
        PaperMainline mainline = requireEditableMainline(projectId, mainlineId, userId, roleCode);
        PaperMainlineNode node = requireNode(mainline.getId(), nodeId);
        Map<String, Object> before = nodeState(node);
        if (request != null) {
            if (request.stage() != null) {
                String stage = normalizeStage(request.stage());
                if (stage == null) {
                    throw new BusinessException(ResultCode.PARAM_INVALID, "请选择合法的研究阶段");
                }
                node.setStage(stage);
            }
            if (request.title() != null) {
                String title = trimToNull(request.title());
                if (title == null) {
                    throw new BusinessException(ResultCode.PARAM_INVALID, "节点标题不能为空");
                }
                node.setTitle(truncate(title, TITLE_MAX));
            }
            if (request.summary() != null) {
                node.setSummary(truncate(trimToNull(request.summary()), SUMMARY_MAX));
            }
            if (request.content() != null) {
                node.setContent(truncate(trimToNull(request.content()), CONTENT_MAX));
            }
            if (request.methodMark() != null) {
                node.setMethodMark(normalizeMethodMark(request.methodMark(), node.getStage()));
            }
            if (request.methodMarkReason() != null) {
                node.setMethodMarkReason(truncate(trimToNull(request.methodMarkReason()), REASON_MAX));
            }
            if (request.needsConfirmation() != null) {
                node.setNeedsConfirmation(request.needsConfirmation() ? 1 : 0);
            }
            if (request.sortOrder() != null) {
                node.setSortOrder(request.sortOrder());
            }
        }
        if (!STAGE_METHOD.equals(node.getStage())) {
            node.setMethodMark(null);
            node.setMethodMarkReason(null);
        }
        node.setUpdatedBy(userId);
        nodeMapper.updateById(node);
        touchMainline(mainline, userId);
        logChange(mainline, "NODE", node.getId(), "UPDATE", "编辑研究主线节点「" + node.getTitle() + "」",
                before, nodeState(node), userId);
        return buildDetail(mainline, allVersions(mainline.getProjectId(), mainline.getPaperId()),
                findFormal(mainline.getProjectId(), mainline.getPaperId()));
    }

    public PaperMainlineDetailResponse deleteNode(Long projectId, Long mainlineId, Long nodeId,
                                                  Long userId, String roleCode) {
        PaperMainline mainline = requireEditableMainline(projectId, mainlineId, userId, roleCode);
        PaperMainlineNode node = requireNode(mainline.getId(), nodeId);
        Map<String, Object> before = nodeState(node);
        transactionTemplate.execute(tx -> {
            softDeleteEdgesOfNode(mainline.getId(), node.getId());
            evidenceMapper.update(null, new LambdaUpdateWrapper<PaperMainlineEvidence>()
                    .eq(PaperMainlineEvidence::getMainlineId, mainline.getId())
                    .eq(PaperMainlineEvidence::getNodeId, node.getId())
                    .eq(PaperMainlineEvidence::getDeleted, 0L)
                    .setSql("deleted = id"));
            nodeMapper.update(null, new LambdaUpdateWrapper<PaperMainlineNode>()
                    .eq(PaperMainlineNode::getId, node.getId())
                    .setSql("deleted = id"));
            return null;
        });
        touchMainline(mainline, userId);
        logChange(mainline, "NODE", node.getId(), "DELETE", "删除研究主线节点「" + node.getTitle() + "」",
                before, null, userId);
        return buildDetail(mainline, allVersions(mainline.getProjectId(), mainline.getPaperId()),
                findFormal(mainline.getProjectId(), mainline.getPaperId()));
    }

    // ------------------------------------------------------------------ 连接编辑

    public PaperMainlineDetailResponse createEdge(Long projectId, Long mainlineId,
                                                  PaperMainlineEdgeRequest request,
                                                  Long userId, String roleCode) {
        PaperMainline mainline = requireEditableMainline(projectId, mainlineId, userId, roleCode);
        if (request == null || request.sourceNodeId() == null || request.targetNodeId() == null) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "请选择连接的起点节点与终点节点");
        }
        PaperMainlineNode source = requireNode(mainline.getId(), request.sourceNodeId());
        PaperMainlineNode target = requireNode(mainline.getId(), request.targetNodeId());
        String edgeType = normalizeEdgeType(request.edgeType());
        validateEdge(mainline.getId(), null, source, target, edgeType);
        PaperMainlineEdge entity = new PaperMainlineEdge();
        entity.setMainlineId(mainline.getId());
        entity.setProjectId(mainline.getProjectId());
        entity.setPaperId(mainline.getPaperId());
        entity.setSourceNodeId(source.getId());
        entity.setTargetNodeId(target.getId());
        entity.setEdgeType(edgeType);
        entity.setLabel(truncate(trimToNull(request.label()), 64));
        entity.setDescription(truncate(trimToNull(request.description()), 1000));
        entity.setOriginFormalRelationId(validOriginFormalRelation(request.originFormalRelationId()));
        entity.setNeedsConfirmation(isTrue(request.needsConfirmation()) ? 1 : 0);
        entity.setSortOrder(request.sortOrder() != null ? request.sortOrder() : nextEdgeSortOrder(mainline.getId()));
        entity.setCreatedBy(userId);
        entity.setUpdatedBy(userId);
        edgeMapper.insert(entity);
        touchMainline(mainline, userId);
        logChange(mainline, "EDGE", entity.getId(), "CREATE",
                "新增研究主线连接「" + source.getTitle() + "」→「" + target.getTitle() + "」",
                null, edgeState(entity), userId);
        return buildDetail(mainline, allVersions(mainline.getProjectId(), mainline.getPaperId()),
                findFormal(mainline.getProjectId(), mainline.getPaperId()));
    }

    public PaperMainlineDetailResponse updateEdge(Long projectId, Long mainlineId, Long edgeId,
                                                  PaperMainlineEdgeRequest request,
                                                  Long userId, String roleCode) {
        PaperMainline mainline = requireEditableMainline(projectId, mainlineId, userId, roleCode);
        PaperMainlineEdge edge = requireEdge(mainline.getId(), edgeId);
        Map<String, Object> before = edgeState(edge);
        if (request != null) {
            Long sourceId = request.sourceNodeId() != null ? request.sourceNodeId() : edge.getSourceNodeId();
            Long targetId = request.targetNodeId() != null ? request.targetNodeId() : edge.getTargetNodeId();
            PaperMainlineNode source = requireNode(mainline.getId(), sourceId);
            PaperMainlineNode target = requireNode(mainline.getId(), targetId);
            String edgeType = request.edgeType() != null
                    ? normalizeEdgeType(request.edgeType()) : edge.getEdgeType();
            validateEdge(mainline.getId(), edge.getId(), source, target, edgeType);
            edge.setSourceNodeId(source.getId());
            edge.setTargetNodeId(target.getId());
            edge.setEdgeType(edgeType);
            if (request.label() != null) {
                edge.setLabel(truncate(trimToNull(request.label()), 64));
            }
            if (request.description() != null) {
                edge.setDescription(truncate(trimToNull(request.description()), 1000));
            }
            if (request.needsConfirmation() != null) {
                edge.setNeedsConfirmation(request.needsConfirmation() ? 1 : 0);
            }
            if (request.sortOrder() != null) {
                edge.setSortOrder(request.sortOrder());
            }
        }
        edge.setUpdatedBy(userId);
        edgeMapper.updateById(edge);
        touchMainline(mainline, userId);
        logChange(mainline, "EDGE", edge.getId(), "UPDATE", "编辑研究主线连接", before, edgeState(edge), userId);
        return buildDetail(mainline, allVersions(mainline.getProjectId(), mainline.getPaperId()),
                findFormal(mainline.getProjectId(), mainline.getPaperId()));
    }

    public PaperMainlineDetailResponse deleteEdge(Long projectId, Long mainlineId, Long edgeId,
                                                  Long userId, String roleCode) {
        PaperMainline mainline = requireEditableMainline(projectId, mainlineId, userId, roleCode);
        PaperMainlineEdge edge = requireEdge(mainline.getId(), edgeId);
        Map<String, Object> before = edgeState(edge);
        transactionTemplate.execute(tx -> {
            evidenceMapper.update(null, new LambdaUpdateWrapper<PaperMainlineEvidence>()
                    .eq(PaperMainlineEvidence::getMainlineId, mainline.getId())
                    .eq(PaperMainlineEvidence::getEdgeId, edge.getId())
                    .eq(PaperMainlineEvidence::getDeleted, 0L)
                    .setSql("deleted = id"));
            edgeMapper.update(null, new LambdaUpdateWrapper<PaperMainlineEdge>()
                    .eq(PaperMainlineEdge::getId, edge.getId())
                    .setSql("deleted = id"));
            return null;
        });
        touchMainline(mainline, userId);
        logChange(mainline, "EDGE", edge.getId(), "DELETE", "删除研究主线连接", before, null, userId);
        return buildDetail(mainline, allVersions(mainline.getProjectId(), mainline.getPaperId()),
                findFormal(mainline.getProjectId(), mainline.getPaperId()));
    }

    // ------------------------------------------------------------------ 生成解析与校验

    private List<String> missingStages(List<PaperGraphFormalNode> formalNodes) {
        return PaperMainlineRules.missingStages(formalNodes);
    }

    private String buildPrompt(PaperContext context, PaperGraphFormal formal,
                               List<PaperGraphFormalNode> formalNodes,
                               List<PaperGraphFormalRelation> formalRelations,
                               List<PaperGraphFormalEvidence> formalEvidences,
                               List<String> missingStages) {
        Paper paper = context.paper();
        Map<Long, List<Map<String, Object>>> evidenceByNode = new LinkedHashMap<>();
        Map<Long, List<Map<String, Object>>> evidenceByRelation = new LinkedHashMap<>();
        for (PaperGraphFormalEvidence evidence : formalEvidences) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("formalEvidenceId", evidence.getId());
            item.put("evidenceNature", evidence.getEvidenceNature());
            item.put("sourceKind", evidence.getSourceKind());
            item.put("pageNumber", evidence.getPageNumber());
            item.put("section", evidence.getSection());
            item.put("evidenceText", truncate(evidence.getEvidenceText(), 320));
            item.put("reasoning", truncate(evidence.getReasoning(), 320));
            item.put("evidenceLevel", evidence.getEvidenceLevel());
            if (evidence.getNodeId() != null) {
                evidenceByNode.computeIfAbsent(evidence.getNodeId(), key -> new ArrayList<>()).add(item);
            }
            if (evidence.getRelationId() != null) {
                evidenceByRelation.computeIfAbsent(evidence.getRelationId(), key -> new ArrayList<>()).add(item);
            }
        }
        List<Map<String, Object>> nodePayload = new ArrayList<>();
        for (PaperGraphFormalNode node : formalNodes) {
            if (PaperGraphSchema.TYPE_PAPER.equals(node.getKnowledgeType())
                    || PaperGraphSchema.TYPE_BOARD.equals(node.getKnowledgeType())) {
                continue;
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("formalNodeId", node.getId());
            item.put("board", node.getBoard());
            item.put("knowledgeType", node.getKnowledgeType());
            item.put("title", node.getTitle());
            item.put("summary", truncate(node.getSummary(), 300));
            item.put("content", truncate(node.getContent(), 800));
            item.put("methodNature", node.getMethodNature());
            item.put("needsConfirmation", isTrue(node.getNeedsConfirmation()));
            item.put("evidence", evidenceByNode.getOrDefault(node.getId(), List.of()));
            nodePayload.add(item);
        }
        List<Map<String, Object>> relationPayload = new ArrayList<>();
        for (PaperGraphFormalRelation relation : formalRelations) {
            if (!"SEMANTIC".equals(relation.getRelationKind())) {
                continue;
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("formalRelationId", relation.getId());
            item.put("sourceFormalNodeId", relation.getSourceNodeId());
            item.put("targetFormalNodeId", relation.getTargetNodeId());
            item.put("relationType", relation.getRelationType());
            item.put("label", relation.getLabel());
            item.put("description", truncate(relation.getDescription(), 300));
            item.put("evidenceNature", relation.getEvidenceNature());
            item.put("evidence", evidenceByRelation.getOrDefault(relation.getId(), List.of()));
            relationPayload.add(item);
        }
        Map<String, Object> graph = new LinkedHashMap<>();
        graph.put("formalId", formal.getId());
        graph.put("revision", formal.getRevision());
        graph.put("nodes", nodePayload);
        graph.put("relations", relationPayload);

        Map<String, Object> payload = new LinkedHashMap<>();
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("paperId", paper.getId());
        meta.put("title", safe(paper.getTitle()));
        meta.put("abstract", truncate(safe(paper.getAbstractText()), 1200));
        payload.put("paper", meta);
        payload.put("formalGraph", graph);
        payload.put("missingStages", missingStages);
        if (!missingStages.isEmpty()) {
            payload.put("paperExcerpt", supplementExcerpt(context.segments()));
        }
        return "以下为当前论文的正式图谱内容与缺失阶段信息，请整理研究主线流程图 JSON：\n"
                + JsonUtils.toJson(payload);
    }

    private String supplementExcerpt(List<Segment> segments) {
        if (segments == null || segments.isEmpty()) {
            return "";
        }
        StringBuilder builder = new StringBuilder();
        for (Segment segment : segments) {
            if (builder.length() >= MAX_SUPPLEMENT_CHARS) {
                break;
            }
            String text = segment.text() == null ? "" : segment.text();
            int remaining = MAX_SUPPLEMENT_CHARS - builder.length();
            if (text.length() > remaining) {
                text = text.substring(0, remaining);
            }
            builder.append(text).append('\n');
        }
        return builder.toString();
    }

    private List<NodePlan> parseNodes(Map<String, Object> response,
                                      Map<Long, PaperGraphFormalNode> formalNodeMap,
                                      Map<Long, PaperGraphFormalEvidence> formalEvidenceMap,
                                      Map<Long, List<PaperGraphFormalEvidence>> nodeEvidences,
                                      List<ChunkRef> chunkRefs, List<PageRef> pageRefs,
                                      List<Map<String, Object>> issues) {
        List<NodePlan> plans = new ArrayList<>();
        Set<String> usedKeys = new HashSet<>();
        int order = 0;
        for (Map<String, Object> raw : asMapList(response.get("nodes"))) {
            String key = trimToNull(raw.get("key") == null ? null : String.valueOf(raw.get("key")));
            if (key == null) {
                key = "n" + (order + 1);
            }
            key = makeUniqueKey(key, usedKeys);
            String stage = normalizeStage(str(raw.get("stage")));
            if (stage == null) {
                issues.add(issue("NODE", key, "INVALID_STAGE", "节点阶段不在固定五阶段内，已忽略"));
                continue;
            }
            String title = trimToNull(str(raw.get("title")));
            if (title == null) {
                issues.add(issue("NODE", key, "MISSING_FIELD", "节点缺少标题，已忽略"));
                continue;
            }
            NodePlan plan = new NodePlan();
            plan.key = key;
            plan.stage = stage;
            plan.title = truncate(title, TITLE_MAX);
            plan.summary = truncate(trimToNull(str(raw.get("summary"))), SUMMARY_MAX);
            plan.content = truncate(trimToNull(str(raw.get("content"))), CONTENT_MAX);
            Long originNodeId = toLong(raw.get("originFormalNodeId"));
            plan.originFormalNodeId = originNodeId != null && formalNodeMap.containsKey(originNodeId)
                    ? originNodeId : null;
            plan.sortOrder = order++;

            List<EvidencePlan> evidencePlans = parseEvidenceRefs(raw.get("evidenceRefs"),
                    formalEvidenceMap, chunkRefs, pageRefs, issues, "NODE:" + key);
            // 节点未给出证据时，自动关联来源正式节点的现有证据
            if (evidencePlans.isEmpty() && plan.originFormalNodeId != null) {
                for (PaperGraphFormalEvidence evidence
                        : nodeEvidences.getOrDefault(plan.originFormalNodeId, List.of())) {
                    evidencePlans.add(fromFormalEvidence(evidence));
                }
            }
            plan.evidence = evidencePlans;

            boolean needsConfirmation = toBoolean(raw.get("needsConfirmation"));
            if (STAGE_METHOD.equals(stage)) {
                String mark = normalizeMethodMark(str(raw.get("methodMark")), stage);
                if (mark == null) {
                    mark = MARK_UNCONFIRMED;
                }
                plan.methodMark = mark;
                plan.methodMarkReason = truncate(trimToNull(str(raw.get("methodMarkReason"))), REASON_MAX);
                if (MARK_INNOVATIVE.equals(mark) || MARK_IMPROVED.equals(mark)) {
                    boolean hasDirectEvidence = evidencePlans.stream()
                            .anyMatch(item -> PaperGraphSchema.EVIDENCE_DIRECT.equals(item.evidenceNature));
                    if (!hasDirectEvidence) {
                        plan.methodMark = MARK_UNCONFIRMED;
                        needsConfirmation = true;
                        issues.add(issue("NODE", key, "METHOD_MARK_UNVERIFIED",
                                "「" + plan.title + "」的创新/改进标记缺少直接原文证据，已标记为待确认"));
                    }
                }
                if (MARK_UNCONFIRMED.equals(plan.methodMark)) {
                    needsConfirmation = true;
                }
            }
            if (evidencePlans.isEmpty()) {
                needsConfirmation = true;
                issues.add(issue("NODE", key, "MISSING_EVIDENCE", "节点「" + plan.title + "」缺少原文证据"));
            }
            plan.needsConfirmation = needsConfirmation;
            plans.add(plan);
        }
        return plans;
    }

    private List<EdgeKeyPlan> parseEdges(Map<String, Object> response, List<NodePlan> nodePlans,
                                         Map<Long, PaperGraphFormalRelation> formalRelationMap,
                                         Map<Long, List<PaperGraphFormalEvidence>> relationEvidences,
                                         Map<Long, PaperGraphFormalEvidence> formalEvidenceMap,
                                         List<ChunkRef> chunkRefs, List<PageRef> pageRefs,
                                         List<Map<String, Object>> issues) {
        Map<String, NodePlan> byKey = new LinkedHashMap<>();
        for (NodePlan plan : nodePlans) {
            byKey.put(plan.key, plan);
        }
        List<EdgeKeyPlan> plans = new ArrayList<>();
        Set<String> usedPairs = new HashSet<>();
        int order = 0;
        for (Map<String, Object> raw : asMapList(response.get("edges"))) {
            String sourceKey = trimToNull(str(raw.get("sourceKey")));
            String targetKey = trimToNull(str(raw.get("targetKey")));
            NodePlan source = sourceKey == null ? null : byKey.get(sourceKey);
            NodePlan target = targetKey == null ? null : byKey.get(targetKey);
            if (source == null || target == null) {
                issues.add(issue("EDGE", sourceKey + "->" + targetKey, "INVALID_ENDPOINT",
                        "连接引用了不存在的节点，已忽略"));
                continue;
            }
            if (Objects.equals(source.key, target.key)) {
                issues.add(issue("EDGE", sourceKey + "->" + targetKey, "SELF_LOOP", "连接起点与终点相同，已忽略"));
                continue;
            }
            String edgeType = normalizeEdgeType(str(raw.get("edgeType")));
            if (EDGE_VERIFY.equals(edgeType) && !PaperMainlineRules.verifyAllowed(source.stage, target.stage)) {
                issues.add(issue("EDGE", sourceKey + "->" + targetKey, "INVALID_VERIFY",
                        "验证关联只能由实验结果指向方法或模块，已忽略该连接"));
                continue;
            }
            String pairKey = source.key + "|" + target.key + "|" + edgeType;
            if (!usedPairs.add(pairKey)) {
                continue;
            }
            EdgeKeyPlan plan = new EdgeKeyPlan();
            plan.sourceKey = source.key;
            plan.targetKey = target.key;
            plan.edgeType = edgeType;
            plan.label = truncate(trimToNull(str(raw.get("label"))), 64);
            plan.description = truncate(trimToNull(str(raw.get("description"))), 1000);
            Long originRelationId = toLong(raw.get("originFormalRelationId"));
            plan.originFormalRelationId = originRelationId != null
                    && formalRelationMap.containsKey(originRelationId) ? originRelationId : null;
            plan.sortOrder = order++;
            List<EvidencePlan> evidencePlans = parseEvidenceRefs(raw.get("evidenceRefs"),
                    formalEvidenceMap, chunkRefs, pageRefs, issues, "EDGE:" + pairKey);
            if (evidencePlans.isEmpty() && plan.originFormalRelationId != null) {
                for (PaperGraphFormalEvidence evidence
                        : relationEvidences.getOrDefault(plan.originFormalRelationId, List.of())) {
                    evidencePlans.add(fromFormalEvidence(evidence));
                }
            }
            plan.evidence = evidencePlans;
            boolean needsConfirmation = toBoolean(raw.get("needsConfirmation"));
            if (EDGE_VERIFY.equals(edgeType) && evidencePlans.isEmpty()) {
                needsConfirmation = true;
                issues.add(issue("EDGE", pairKey, "MISSING_EVIDENCE",
                        "验证关联「" + source.title + "」→「" + target.title + "」缺少原文依据"));
            }
            plan.needsConfirmation = needsConfirmation;
            plans.add(plan);
        }
        return plans;
    }

    private List<EvidencePlan> parseEvidenceRefs(Object rawRefs,
                                                 Map<Long, PaperGraphFormalEvidence> formalEvidenceMap,
                                                 List<ChunkRef> chunkRefs, List<PageRef> pageRefs,
                                                 List<Map<String, Object>> issues, String targetLabel) {
        List<EvidencePlan> plans = new ArrayList<>();
        for (Map<String, Object> raw : asMapList(rawRefs)) {
            Long formalEvidenceId = toLong(raw.get("formalEvidenceId"));
            if (formalEvidenceId != null && formalEvidenceMap.containsKey(formalEvidenceId)) {
                plans.add(fromFormalEvidence(formalEvidenceMap.get(formalEvidenceId)));
                continue;
            }
            String evidenceText = trimToNull(str(raw.get("evidenceText")));
            if (formalEvidenceId != null) {
                // 引用了不存在的证据 ID，不采信模型写入的原文摘录，避免编造
                issues.add(issue("EVIDENCE", targetLabel, "INVALID_EVIDENCE_REF",
                        "证据引用 #" + formalEvidenceId + " 不存在，已忽略"));
                continue;
            }
            if (evidenceText == null) {
                continue;
            }
            String nature = PaperGraphSchema.normalizeEvidenceNature(str(raw.get("evidenceNature")));
            if (nature == null) {
                nature = PaperGraphSchema.EVIDENCE_DIRECT;
            }
            String sourceKind = PaperGraphSchema.normalizeSourceKind(str(raw.get("sourceKind")));
            String reasoning = truncate(trimToNull(str(raw.get("reasoning"))), 1000);
            String level = PaperGraphSchema.normalizeEvidenceLevel(str(raw.get("evidenceLevel")));
            String text = truncate(evidenceText, 1200);
            EvidenceMatch match = PaperGraphValidation.matchEvidence(text, chunkRefs, pageRefs);
            if (match == null) {
                plans.add(new EvidencePlan(null, nature, sourceKind, null, null, null, text,
                        reasoning, level, true));
                issues.add(issue("EVIDENCE", targetLabel, "EVIDENCE_NOT_MATCHED",
                        "补充证据未能在论文原文中命中，已标记待确认且不写入页码"));
                continue;
            }
            plans.add(new EvidencePlan(null, nature, sourceKind, match.chunkId(), match.pageNumber(),
                    match.section(), text, reasoning, level, false));
        }
        return plans;
    }

    private EvidencePlan fromFormalEvidence(PaperGraphFormalEvidence evidence) {
        return new EvidencePlan(evidence.getId(),
                PaperGraphSchema.isEvidenceNature(evidence.getEvidenceNature())
                        ? evidence.getEvidenceNature() : PaperGraphSchema.EVIDENCE_DIRECT,
                PaperGraphSchema.normalizeSourceKind(evidence.getSourceKind()),
                evidence.getChunkId(), evidence.getPageNumber(), evidence.getSection(),
                evidence.getEvidenceText(), evidence.getReasoning(), evidence.getEvidenceLevel(),
                false);
    }

    private void persistMainline(PaperMainline mainline, List<NodePlan> nodePlans,
                                 List<EdgeKeyPlan> edgePlans, Map<String, Object> validationReport,
                                 Long userId, int[] evidenceCount) {
        // 旧生效版本归档保留，不覆盖历史内容
        List<PaperMainline> versions = allVersions(mainline.getProjectId(), mainline.getPaperId());
        for (PaperMainline row : versions) {
            if (!Objects.equals(row.getId(), mainline.getId()) && STATUS_READY.equals(row.getStatus())) {
                mainlineMapper.update(null, new LambdaUpdateWrapper<PaperMainline>()
                        .eq(PaperMainline::getId, row.getId())
                        .set(PaperMainline::getStatus, STATUS_ARCHIVED)
                        .set(PaperMainline::getUpdatedBy, userId));
            }
        }
        // 重试场景：清理本次任务此前可能残留的子表数据（软删除）
        nodeMapper.update(null, new LambdaUpdateWrapper<PaperMainlineNode>()
                .eq(PaperMainlineNode::getMainlineId, mainline.getId())
                .eq(PaperMainlineNode::getDeleted, 0L)
                .setSql("deleted = id"));
        edgeMapper.update(null, new LambdaUpdateWrapper<PaperMainlineEdge>()
                .eq(PaperMainlineEdge::getMainlineId, mainline.getId())
                .eq(PaperMainlineEdge::getDeleted, 0L)
                .setSql("deleted = id"));
        evidenceMapper.update(null, new LambdaUpdateWrapper<PaperMainlineEvidence>()
                .eq(PaperMainlineEvidence::getMainlineId, mainline.getId())
                .eq(PaperMainlineEvidence::getDeleted, 0L)
                .setSql("deleted = id"));

        Map<String, Long> nodeIds = new LinkedHashMap<>();
        for (NodePlan plan : nodePlans) {
            PaperMainlineNode entity = new PaperMainlineNode();
            entity.setMainlineId(mainline.getId());
            entity.setProjectId(mainline.getProjectId());
            entity.setPaperId(mainline.getPaperId());
            entity.setStage(plan.stage);
            entity.setTitle(plan.title);
            entity.setSummary(plan.summary);
            entity.setContent(plan.content);
            entity.setMethodMark(plan.methodMark);
            entity.setMethodMarkReason(plan.methodMarkReason);
            entity.setOriginFormalNodeId(plan.originFormalNodeId);
            entity.setNeedsConfirmation(plan.needsConfirmation ? 1 : 0);
            entity.setSortOrder(plan.sortOrder);
            entity.setCreatedBy(userId);
            entity.setUpdatedBy(userId);
            nodeMapper.insert(entity);
            nodeIds.put(plan.key, entity.getId());
            for (EvidencePlan evidence : plan.evidence) {
                insertEvidence(mainline, entity.getId(), null, evidence);
                evidenceCount[0]++;
            }
        }
        for (EdgeKeyPlan plan : edgePlans) {
            Long sourceId = nodeIds.get(plan.sourceKey);
            Long targetId = nodeIds.get(plan.targetKey);
            if (sourceId == null || targetId == null) {
                continue;
            }
            PaperMainlineEdge entity = new PaperMainlineEdge();
            entity.setMainlineId(mainline.getId());
            entity.setProjectId(mainline.getProjectId());
            entity.setPaperId(mainline.getPaperId());
            entity.setSourceNodeId(sourceId);
            entity.setTargetNodeId(targetId);
            entity.setEdgeType(plan.edgeType);
            entity.setLabel(plan.label);
            entity.setDescription(plan.description);
            entity.setOriginFormalRelationId(plan.originFormalRelationId);
            entity.setNeedsConfirmation(plan.needsConfirmation ? 1 : 0);
            entity.setSortOrder(plan.sortOrder);
            entity.setCreatedBy(userId);
            entity.setUpdatedBy(userId);
            edgeMapper.insert(entity);
            for (EvidencePlan evidence : plan.evidence) {
                insertEvidence(mainline, null, entity.getId(), evidence);
                evidenceCount[0]++;
            }
        }
        mainlineMapper.update(null, new LambdaUpdateWrapper<PaperMainline>()
                .eq(PaperMainline::getId, mainline.getId())
                .set(PaperMainline::getStatus, STATUS_READY)
                .set(PaperMainline::getErrorMessage, null)
                .set(PaperMainline::getEditedByUser, 0)
                .set(PaperMainline::getValidationJson, JsonUtils.toJson(validationReport))
                .set(PaperMainline::getUpdatedBy, userId));
        logChange(mainline, "GRAPH", mainline.getId(), "CREATE",
                "AI 生成研究主线版本 v" + mainline.getVersionNo(), null,
                Map.of("mainlineId", mainline.getId(), "versionNo", mainline.getVersionNo(),
                        "nodeCount", nodePlans.size(), "edgeCount", edgePlans.size()), userId);
    }

    private void insertEvidence(PaperMainline mainline, Long nodeId, Long edgeId, EvidencePlan plan) {
        PaperMainlineEvidence entity = new PaperMainlineEvidence();
        entity.setMainlineId(mainline.getId());
        entity.setProjectId(mainline.getProjectId());
        entity.setPaperId(mainline.getPaperId());
        entity.setNodeId(nodeId);
        entity.setEdgeId(edgeId);
        entity.setFormalEvidenceId(plan.formalEvidenceId);
        entity.setEvidenceNature(plan.evidenceNature);
        entity.setSourceKind(plan.sourceKind);
        entity.setChunkId(plan.chunkId);
        entity.setPageNumber(plan.pageNumber);
        entity.setSection(plan.section);
        entity.setEvidenceText(plan.evidenceText);
        entity.setReasoning(plan.reasoning);
        entity.setEvidenceLevel(plan.evidenceLevel);
        entity.setNeedsConfirmation(plan.needsConfirmation ? 1 : 0);
        evidenceMapper.insert(entity);
    }

    private Map<String, Object> callJson(EffectiveModelResolver.ResolvedModel model, String systemPrompt,
                                         String userPrompt, String stageName) {
        RuntimeException lastError = null;
        for (int attempt = 1; attempt <= 2; attempt++) {
            try {
                String raw = model.client().complete(systemPrompt, userPrompt);
                Map<String, Object> parsed = parseJsonObject(raw);
                if (parsed != null && parsed.get("nodes") instanceof List<?>) {
                    return parsed;
                }
                if (parsed == null) {
                    Map<String, Object> salvaged = salvageNodesObject(raw);
                    if (salvaged != null) {
                        log.warn("{}输出被截断，已保留完整节点 {}", stageName, salvaged.get("nodes"));
                        return salvaged;
                    }
                }
                log.warn("{}第 {}/2 次输出无法解析或缺少 nodes 字段", stageName, attempt);
            } catch (RuntimeException ex) {
                lastError = ex;
                log.warn("{}第 {}/2 次模型调用失败：{}", stageName, attempt, ex.getMessage());
            }
        }
        throw new BusinessException(ResultCode.MODEL_CALL_FAILED,
                stageName + "失败，请稍后重试" + (lastError == null ? "" : "：" + lastError.getMessage()));
    }

    // ------------------------------------------------------------------ 详情与版本辅助

    private PaperMainlineDetailResponse buildDetail(PaperMainline row, List<PaperMainline> versions,
                                                    PaperGraphFormal formal) {
        List<PaperMainlineNode> nodes = mainlineNodes(row.getId());
        List<PaperMainlineEdge> edges = mainlineEdges(row.getId());
        List<PaperMainlineEvidence> evidences = mainlineEvidences(row.getId());
        List<NodeItem> nodeItems = new ArrayList<>();
        for (PaperMainlineNode node : nodes) {
            nodeItems.add(new NodeItem(node.getId(), node.getStage(), node.getTitle(),
                    node.getSummary(), node.getContent(), node.getMethodMark(),
                    node.getMethodMarkReason(), node.getOriginFormalNodeId(),
                    isTrue(node.getNeedsConfirmation()), node.getSortOrder() == null ? 0 : node.getSortOrder()));
        }
        List<EdgeItem> edgeItems = new ArrayList<>();
        for (PaperMainlineEdge edge : edges) {
            edgeItems.add(new EdgeItem(edge.getId(), edge.getSourceNodeId(), edge.getTargetNodeId(),
                    edge.getEdgeType(), edge.getLabel(), edge.getDescription(),
                    edge.getOriginFormalRelationId(), isTrue(edge.getNeedsConfirmation()),
                    edge.getSortOrder() == null ? 0 : edge.getSortOrder()));
        }
        List<EvidenceItem> evidenceItems = new ArrayList<>();
        for (PaperMainlineEvidence evidence : evidences) {
            evidenceItems.add(new EvidenceItem(evidence.getId(), evidence.getNodeId(), evidence.getEdgeId(),
                    evidence.getFormalEvidenceId(), evidence.getEvidenceNature(), evidence.getSourceKind(),
                    evidence.getChunkId(), evidence.getPageNumber(), evidence.getSection(),
                    evidence.getEvidenceText(), evidence.getReasoning(), evidence.getEvidenceLevel(),
                    isTrue(evidence.getNeedsConfirmation())));
        }
        List<PaperMainlineVersionItem> versionItems = new ArrayList<>();
        for (PaperMainline version : versions) {
            versionItems.add(toVersionItem(version));
        }
        boolean stale = false;
        String staleReason = null;
        if (STATUS_READY.equals(row.getStatus()) && formal != null) {
            if (!Objects.equals(row.getSourceFormalId(), formal.getId())) {
                stale = true;
                staleReason = "层级图谱已重新生成或审核，当前研究主线可能不是最新版本";
            } else if (!Objects.equals(row.getSourceFormalRevision(), formal.getRevision())) {
                stale = true;
                staleReason = "层级图谱修订号已变化（生成时修订 "
                        + row.getSourceFormalRevision() + "，当前修订 " + formal.getRevision()
                        + "），当前研究主线可能不是最新版本";
            } else if (!Objects.equals(row.getSourceFormalUpdatedAt(), formal.getUpdatedAt())) {
                stale = true;
                staleReason = "层级图谱内容已修改，当前研究主线可能不是最新版本";
            }
        }
        return new PaperMainlineDetailResponse(row.getId(), row.getProjectId(), row.getPaperId(),
                row.getVersionNo(), row.getStatus(), row.getSourceFormalId(), row.getSourceFormalRevision(),
                row.getSourceFormalUpdatedAt(), formal == null ? null : formal.getRevision(),
                stale, staleReason, row.getModelName(), isTrue(row.getEditedByUser()),
                row.getCreatedAt(), row.getUpdatedAt(), parseMap(row.getValidationJson()),
                row.getErrorMessage(), nodeItems.size(), edgeItems.size(), evidenceItems.size(),
                nodeItems, edgeItems, evidenceItems, versionItems);
    }

    private PaperMainlineVersionItem toVersionItem(PaperMainline row) {
        long nodeCount = nodeMapper.selectCount(new LambdaQueryWrapper<PaperMainlineNode>()
                .eq(PaperMainlineNode::getMainlineId, row.getId())
                .eq(PaperMainlineNode::getDeleted, 0L));
        long edgeCount = edgeMapper.selectCount(new LambdaQueryWrapper<PaperMainlineEdge>()
                .eq(PaperMainlineEdge::getMainlineId, row.getId())
                .eq(PaperMainlineEdge::getDeleted, 0L));
        return new PaperMainlineVersionItem(row.getId(), row.getVersionNo(), row.getStatus(),
                row.getSourceFormalId(), row.getSourceFormalRevision(), row.getSourceFormalUpdatedAt(),
                row.getModelName(), isTrue(row.getEditedByUser()), (int) nodeCount, (int) edgeCount,
                row.getCreatedAt(), row.getUpdatedAt(), row.getErrorMessage());
    }

    private PaperMainline loadOrCreateMainline(TaskRecord task, PaperGraphFormal formal,
                                               EffectiveModelResolver.ResolvedModel model, Long userId) {
        List<PaperMainline> byTask = mainlineMapper.selectList(new LambdaQueryWrapper<PaperMainline>()
                .eq(PaperMainline::getTaskId, task.getId())
                .eq(PaperMainline::getDeleted, 0L)
                .orderByDesc(PaperMainline::getId)
                .last("LIMIT 1"));
        if (!byTask.isEmpty()) {
            return byTask.get(0);
        }
        List<PaperMainline> existing = allVersions(task.getProjectId(), task.getBusinessId());
        int maxVersion = 0;
        for (PaperMainline row : existing) {
            if (row.getVersionNo() != null && row.getVersionNo() > maxVersion) {
                maxVersion = row.getVersionNo();
            }
        }
        PaperMainline row = new PaperMainline();
        row.setProjectId(task.getProjectId());
        row.setPaperId(task.getBusinessId());
        row.setVersionNo(maxVersion + 1);
        row.setStatus(STATUS_GENERATING);
        row.setSourceFormalId(formal.getId());
        row.setSourceFormalRevision(formal.getRevision());
        row.setSourceFormalUpdatedAt(formal.getUpdatedAt());
        row.setTaskId(task.getId());
        row.setModelName(model.modelName());
        row.setModelProfileId(model.profileId());
        row.setEditedByUser(0);
        row.setCreatedBy(userId);
        row.setUpdatedBy(userId);
        mainlineMapper.insert(row);
        taskService.saveOutputData(task.getId(), JsonUtils.toJson(Map.of("mainlineId", row.getId())));
        return row;
    }

    private void markFailed(PaperMainline mainline, String message, Long userId) {
        if (mainline == null || mainline.getId() == null) {
            return;
        }
        try {
            mainlineMapper.update(null, new LambdaUpdateWrapper<PaperMainline>()
                    .eq(PaperMainline::getId, mainline.getId())
                    .set(PaperMainline::getStatus, STATUS_FAILED)
                    .set(PaperMainline::getErrorMessage, truncate(message == null ? "生成失败" : message, 480))
                    .set(PaperMainline::getUpdatedBy, userId));
        } catch (RuntimeException ex) {
            log.warn("更新研究主线失败状态异常 mainlineId={} cause={}", mainline.getId(), ex.getMessage());
        }
    }

    // ------------------------------------------------------------------ 访问与校验辅助

    private PaperGraphFormal findFormal(Long projectId, Long paperId) {
        List<PaperGraphFormal> rows = formalMapper.selectList(new LambdaQueryWrapper<PaperGraphFormal>()
                .eq(PaperGraphFormal::getProjectId, projectId)
                .eq(PaperGraphFormal::getPaperId, paperId)
                .eq(PaperGraphFormal::getDeleted, 0L)
                .orderByDesc(PaperGraphFormal::getId)
                .last("LIMIT 1"));
        return rows.isEmpty() ? null : rows.get(0);
    }

    private List<PaperGraphFormalNode> formalNodes(Long formalId) {
        return formalNodeMapper.selectList(new LambdaQueryWrapper<PaperGraphFormalNode>()
                .eq(PaperGraphFormalNode::getFormalId, formalId)
                .eq(PaperGraphFormalNode::getDeleted, 0L)
                .orderByAsc(PaperGraphFormalNode::getSortOrder)
                .orderByAsc(PaperGraphFormalNode::getId));
    }

    private List<PaperGraphFormalRelation> formalRelations(Long formalId) {
        return formalRelationMapper.selectList(new LambdaQueryWrapper<PaperGraphFormalRelation>()
                .eq(PaperGraphFormalRelation::getFormalId, formalId)
                .eq(PaperGraphFormalRelation::getDeleted, 0L)
                .orderByAsc(PaperGraphFormalRelation::getId));
    }

    private List<PaperGraphFormalEvidence> formalEvidence(Long formalId) {
        return formalEvidenceMapper.selectList(new LambdaQueryWrapper<PaperGraphFormalEvidence>()
                .eq(PaperGraphFormalEvidence::getFormalId, formalId)
                .eq(PaperGraphFormalEvidence::getDeleted, 0L)
                .orderByAsc(PaperGraphFormalEvidence::getId));
    }

    private List<PaperMainline> allVersions(Long projectId, Long paperId) {
        return mainlineMapper.selectList(new LambdaQueryWrapper<PaperMainline>()
                .eq(PaperMainline::getProjectId, projectId)
                .eq(PaperMainline::getPaperId, paperId)
                .eq(PaperMainline::getDeleted, 0L)
                .orderByDesc(PaperMainline::getVersionNo)
                .orderByDesc(PaperMainline::getId));
    }

    private PaperMainline requireMainline(Long projectId, Long paperId, Long mainlineId) {
        PaperMainline row = mainlineMapper.selectById(mainlineId);
        if (row == null || isDeleted(row.getDeleted()) || !Objects.equals(projectId, row.getProjectId())
                || !Objects.equals(paperId, row.getPaperId())) {
            throw new BusinessException(ResultCode.NOT_FOUND, "研究主线不存在");
        }
        return row;
    }

    private PaperMainline requireEditableMainline(Long projectId, Long mainlineId,
                                                  Long userId, String roleCode) {
        accessGuard.require(projectId, userId, roleCode);
        PaperMainline row = mainlineMapper.selectById(mainlineId);
        if (row == null || isDeleted(row.getDeleted()) || !Objects.equals(projectId, row.getProjectId())) {
            throw new BusinessException(ResultCode.NOT_FOUND, "研究主线不存在");
        }
        paperService.requireAccessible(row.getPaperId(), userId, roleCode);
        if (!STATUS_READY.equals(row.getStatus())) {
            throw new BusinessException(ResultCode.STATE_CONFLICT, "仅当前生效的研究主线版本可以编辑，请先恢复该版本");
        }
        return row;
    }

    private List<PaperMainlineNode> mainlineNodes(Long mainlineId) {
        return nodeMapper.selectList(new LambdaQueryWrapper<PaperMainlineNode>()
                .eq(PaperMainlineNode::getMainlineId, mainlineId)
                .eq(PaperMainlineNode::getDeleted, 0L)
                .orderByAsc(PaperMainlineNode::getSortOrder)
                .orderByAsc(PaperMainlineNode::getId));
    }

    private List<PaperMainlineEdge> mainlineEdges(Long mainlineId) {
        return edgeMapper.selectList(new LambdaQueryWrapper<PaperMainlineEdge>()
                .eq(PaperMainlineEdge::getMainlineId, mainlineId)
                .eq(PaperMainlineEdge::getDeleted, 0L)
                .orderByAsc(PaperMainlineEdge::getSortOrder)
                .orderByAsc(PaperMainlineEdge::getId));
    }

    private List<PaperMainlineEvidence> mainlineEvidences(Long mainlineId) {
        return evidenceMapper.selectList(new LambdaQueryWrapper<PaperMainlineEvidence>()
                .eq(PaperMainlineEvidence::getMainlineId, mainlineId)
                .eq(PaperMainlineEvidence::getDeleted, 0L)
                .orderByAsc(PaperMainlineEvidence::getId));
    }

    private PaperMainlineNode requireNode(Long mainlineId, Long nodeId) {
        PaperMainlineNode node = nodeMapper.selectById(nodeId);
        if (node == null || isDeleted(node.getDeleted())
                || !Objects.equals(mainlineId, node.getMainlineId())) {
            throw new BusinessException(ResultCode.NOT_FOUND, "研究主线节点不存在");
        }
        return node;
    }

    private PaperMainlineEdge requireEdge(Long mainlineId, Long edgeId) {
        PaperMainlineEdge edge = edgeMapper.selectById(edgeId);
        if (edge == null || isDeleted(edge.getDeleted())
                || !Objects.equals(mainlineId, edge.getMainlineId())) {
            throw new BusinessException(ResultCode.NOT_FOUND, "研究主线连接不存在");
        }
        return edge;
    }

    private void validateEdge(Long mainlineId, Long excludeEdgeId, PaperMainlineNode source,
                              PaperMainlineNode target, String edgeType) {
        if (Objects.equals(source.getId(), target.getId())) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "连接起点与终点不能是同一节点");
        }
        if (EDGE_VERIFY.equals(edgeType)
                && !PaperMainlineRules.verifyAllowed(source.getStage(), target.getStage())) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                    "验证关联只能由实验结果节点指向核心研究方法节点");
        }
        Long duplicated = edgeMapper.selectCount(new LambdaQueryWrapper<PaperMainlineEdge>()
                .eq(PaperMainlineEdge::getMainlineId, mainlineId)
                .eq(PaperMainlineEdge::getSourceNodeId, source.getId())
                .eq(PaperMainlineEdge::getTargetNodeId, target.getId())
                .eq(PaperMainlineEdge::getEdgeType, edgeType)
                .eq(PaperMainlineEdge::getDeleted, 0L)
                .ne(excludeEdgeId != null, PaperMainlineEdge::getId, excludeEdgeId));
        if (duplicated != null && duplicated > 0) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "相同起点、终点与类型的连接已存在");
        }
    }

    private void softDeleteEdgesOfNode(Long mainlineId, Long nodeId) {
        List<PaperMainlineEdge> edges = edgeMapper.selectList(new LambdaQueryWrapper<PaperMainlineEdge>()
                .eq(PaperMainlineEdge::getMainlineId, mainlineId)
                .eq(PaperMainlineEdge::getDeleted, 0L)
                .and(wrapper -> wrapper.eq(PaperMainlineEdge::getSourceNodeId, nodeId)
                        .or().eq(PaperMainlineEdge::getTargetNodeId, nodeId)));
        for (PaperMainlineEdge edge : edges) {
            evidenceMapper.update(null, new LambdaUpdateWrapper<PaperMainlineEvidence>()
                    .eq(PaperMainlineEvidence::getMainlineId, mainlineId)
                    .eq(PaperMainlineEvidence::getEdgeId, edge.getId())
                    .eq(PaperMainlineEvidence::getDeleted, 0L)
                    .setSql("deleted = id"));
            edgeMapper.update(null, new LambdaUpdateWrapper<PaperMainlineEdge>()
                    .eq(PaperMainlineEdge::getId, edge.getId())
                    .setSql("deleted = id"));
        }
    }

    private Long validOriginFormalNode(Long originFormalNodeId) {
        if (originFormalNodeId == null) {
            return null;
        }
        PaperGraphFormalNode node = formalNodeMapper.selectById(originFormalNodeId);
        if (node == null || isDeleted(node.getDeleted())) {
            return null;
        }
        return originFormalNodeId;
    }

    private Long validOriginFormalRelation(Long originRelationId) {
        if (originRelationId == null) {
            return null;
        }
        PaperGraphFormalRelation relation = formalRelationMapper.selectById(originRelationId);
        if (relation == null || isDeleted(relation.getDeleted())) {
            return null;
        }
        return originRelationId;
    }

    private int nextNodeSortOrder(Long mainlineId, String stage) {
        List<PaperMainlineNode> nodes = mainlineNodes(mainlineId);
        int max = 0;
        for (PaperMainlineNode node : nodes) {
            if (stage.equals(node.getStage()) && node.getSortOrder() != null && node.getSortOrder() > max) {
                max = node.getSortOrder();
            }
        }
        return max + 1;
    }

    private int nextEdgeSortOrder(Long mainlineId) {
        List<PaperMainlineEdge> edges = mainlineEdges(mainlineId);
        int max = 0;
        for (PaperMainlineEdge edge : edges) {
            if (edge.getSortOrder() != null && edge.getSortOrder() > max) {
                max = edge.getSortOrder();
            }
        }
        return max + 1;
    }

    private void touchMainline(PaperMainline mainline, Long userId) {
        mainlineMapper.update(null, new LambdaUpdateWrapper<PaperMainline>()
                .eq(PaperMainline::getId, mainline.getId())
                .set(PaperMainline::getEditedByUser, 1)
                .set(PaperMainline::getUpdatedBy, userId));
    }

    private void logChange(PaperMainline mainline, String targetType, Long targetId, String action,
                           String summary, Object before, Object after, Long actorId) {
        PaperGraphChangeLog row = new PaperGraphChangeLog();
        row.setProjectId(mainline.getProjectId());
        row.setPaperId(mainline.getPaperId());
        row.setMainlineId(mainline.getId());
        row.setTargetScope("MAINLINE");
        row.setTargetType(targetType);
        row.setTargetId(targetId);
        row.setAction(action);
        row.setSummary(truncate(summary, 480));
        row.setBeforeJson(before == null ? null : JsonUtils.toJson(before));
        row.setAfterJson(after == null ? null : JsonUtils.toJson(after));
        row.setActorId(actorId);
        changeLogMapper.insert(row);
    }

    private Map<String, Object> nodeState(PaperMainlineNode node) {
        Map<String, Object> state = new LinkedHashMap<>();
        state.put("id", node.getId());
        state.put("stage", node.getStage());
        state.put("title", node.getTitle());
        state.put("summary", node.getSummary());
        state.put("content", node.getContent());
        state.put("methodMark", node.getMethodMark());
        state.put("methodMarkReason", node.getMethodMarkReason());
        state.put("needsConfirmation", isTrue(node.getNeedsConfirmation()));
        state.put("sortOrder", node.getSortOrder());
        return state;
    }

    private Map<String, Object> edgeState(PaperMainlineEdge edge) {
        Map<String, Object> state = new LinkedHashMap<>();
        state.put("id", edge.getId());
        state.put("sourceNodeId", edge.getSourceNodeId());
        state.put("targetNodeId", edge.getTargetNodeId());
        state.put("edgeType", edge.getEdgeType());
        state.put("label", edge.getLabel());
        state.put("description", edge.getDescription());
        state.put("needsConfirmation", isTrue(edge.getNeedsConfirmation()));
        return state;
    }

    private String normalizeStage(String raw) {
        return PaperMainlineRules.normalizeStage(raw);
    }

    private String normalizeMethodMark(String raw, String stage) {
        return PaperMainlineRules.normalizeMethodMark(raw, stage);
    }

    private String normalizeEdgeType(String raw) {
        return PaperMainlineRules.normalizeEdgeType(raw);
    }

    // ------------------------------------------------------------------ 通用辅助

    private Map<String, Object> parseJsonObject(String raw) {
        if (raw == null) {
            return null;
        }
        int start = raw.indexOf('{');
        int end = raw.lastIndexOf('}');
        if (start < 0 || end <= start) {
            return null;
        }
        Map<?, ?> parsed = JsonUtils.fromJson(raw.substring(start, end + 1), Map.class);
        return asMap(parsed);
    }

    private Map<String, Object> salvageNodesObject(String raw) {
        if (raw == null) {
            return null;
        }
        int nodesKey = raw.indexOf("\"nodes\"");
        if (nodesKey < 0) {
            return null;
        }
        int arrayStart = raw.indexOf('[', nodesKey);
        if (arrayStart < 0) {
            return null;
        }
        List<Object> nodes = new ArrayList<>();
        int cursor = arrayStart + 1;
        while (cursor < raw.length()) {
            char current = raw.charAt(cursor);
            if (current == ' ' || current == '\n' || current == '\r' || current == '\t' || current == ',') {
                cursor++;
                continue;
            }
            if (current != '{') {
                break;
            }
            int end = findObjectEnd(raw, cursor);
            if (end < 0) {
                break;
            }
            Map<?, ?> parsed = JsonUtils.fromJson(raw.substring(cursor, end + 1), Map.class);
            if (parsed != null) {
                nodes.add(parsed);
            }
            cursor = end + 1;
        }
        if (nodes.isEmpty()) {
            return null;
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("nodes", nodes);
        result.put("_salvaged", true);
        return result;
    }

    private int findObjectEnd(String raw, int start) {
        int depth = 0;
        boolean inString = false;
        boolean escape = false;
        for (int i = start; i < raw.length(); i++) {
            char ch = raw.charAt(i);
            if (inString) {
                if (escape) {
                    escape = false;
                } else if (ch == '\\') {
                    escape = true;
                } else if (ch == '"') {
                    inString = false;
                }
                continue;
            }
            if (ch == '"') {
                inString = true;
            } else if (ch == '{') {
                depth++;
            } else if (ch == '}') {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        return -1;
    }

    private Map<String, Object> issue(String targetType, String targetKey, String issueType, String message) {
        Map<String, Object> issue = new LinkedHashMap<>();
        issue.put("targetType", targetType);
        issue.put("targetKey", targetKey);
        issue.put("issueType", issueType);
        issue.put("message", message);
        return issue;
    }

    private String makeUniqueKey(String key, Set<String> usedKeys) {
        String candidate = key;
        int suffix = 2;
        while (!usedKeys.add(candidate)) {
            candidate = key + "_" + suffix++;
        }
        return candidate;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> asMap(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> result = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                result.put(String.valueOf(entry.getKey()), entry.getValue());
            }
            return result;
        }
        return null;
    }

    private List<Map<String, Object>> asMapList(Object value) {
        List<Map<String, Object>> result = new ArrayList<>();
        if (value instanceof List<?> list) {
            for (Object item : list) {
                Map<String, Object> map = asMap(item);
                if (map != null) {
                    result.add(map);
                }
            }
        }
        return result;
    }

    private Map<String, Object> parseMap(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        Map<?, ?> parsed = JsonUtils.fromJson(json, Map.class);
        return asMap(parsed);
    }

    private String str(Object value) {
        if (value == null) {
            return null;
        }
        return String.valueOf(value);
    }

    private boolean isDeleted(Long deleted) {
        return deleted != null && deleted != 0L;
    }

    private boolean isTrue(Integer value) {
        return value != null && value != 0;
    }

    private boolean isTrue(Boolean value) {
        return value != null && value;
    }

    private boolean toBoolean(Object value) {
        if (value instanceof Boolean bool) {
            return bool;
        }
        if (value instanceof Number number) {
            return number.intValue() != 0;
        }
        if (value instanceof String text) {
            return "true".equalsIgnoreCase(text.trim()) || "1".equals(text.trim());
        }
        return false;
    }

    private Long toLong(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number number) {
            return number.longValue();
        }
        try {
            String text = String.valueOf(value).trim();
            return text.isEmpty() ? null : Long.parseLong(text);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private String safe(String value) {
        return value == null ? "" : value;
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }

    // ------------------------------------------------------------------ 内部计划模型

    private static final class NodePlan {
        String key;
        String stage;
        String title;
        String summary;
        String content;
        String methodMark;
        String methodMarkReason;
        Long originFormalNodeId;
        boolean needsConfirmation;
        int sortOrder;
        List<EvidencePlan> evidence = new ArrayList<>();
    }

    private static final class EdgeKeyPlan {
        String sourceKey;
        String targetKey;
        String edgeType;
        String label;
        String description;
        Long originFormalRelationId;
        boolean needsConfirmation;
        int sortOrder;
        List<EvidencePlan> evidence = new ArrayList<>();
    }

    private record EvidencePlan(Long formalEvidenceId, String evidenceNature, String sourceKind,
                                Long chunkId, Integer pageNumber, String section, String evidenceText,
                                String reasoning, String evidenceLevel, boolean needsConfirmation) {
    }
}
