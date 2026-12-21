package com.researchos.papergraph;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.researchos.audit.AuditService;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.common.util.JsonUtils;
import com.researchos.graph.KnowledgeRelationTypes;
import com.researchos.literature.PaperService;
import com.researchos.papergraph.PaperGraphDiff.Snapshot;
import com.researchos.papergraph.dto.PaperGraphChangeLogResponse;
import com.researchos.papergraph.dto.PaperGraphDetailResponse;
import com.researchos.papergraph.dto.PaperGraphDetailResponse.EvidenceItem;
import com.researchos.papergraph.dto.PaperGraphDetailResponse.NodeItem;
import com.researchos.papergraph.dto.PaperGraphDetailResponse.RelationItem;
import com.researchos.papergraph.dto.PaperGraphDiffResponse;
import com.researchos.papergraph.dto.PaperGraphDraftSummaryResponse;
import com.researchos.papergraph.dto.PaperGraphEvidenceRequest;
import com.researchos.papergraph.dto.PaperGraphNodeRequest;
import com.researchos.papergraph.dto.PaperGraphRelationRequest;
import com.researchos.papergraph.dto.PaperGraphValidationResponse;
import com.researchos.papergraph.mapper.PaperGraphChangeLogMapper;
import com.researchos.papergraph.mapper.PaperGraphDraftMapper;
import com.researchos.papergraph.mapper.PaperGraphEvidenceMapper;
import com.researchos.papergraph.mapper.PaperGraphFormalEvidenceMapper;
import com.researchos.papergraph.mapper.PaperGraphFormalMapper;
import com.researchos.papergraph.mapper.PaperGraphFormalNodeMapper;
import com.researchos.papergraph.mapper.PaperGraphFormalRelationMapper;
import com.researchos.papergraph.mapper.PaperGraphNodeMapper;
import com.researchos.papergraph.mapper.PaperGraphRelationMapper;
import com.researchos.project.ProjectAccessGuard;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 阶段 4：审核与正式图谱保护。
 *
 * <p>职责：</p>
 * <ul>
 *   <li>草稿整图编辑：节点/关系/层级/内容/类型/实验数据/证据的增删改；</li>
 *   <li>整图校验与整图审核通过，生成/更新正式图谱（修订号递增）；</li>
 *   <li>正式图谱后续直接编辑并自动保存，每次修改写入修改记录（操作人、时间、变更前后）；</li>
 *   <li>新草稿与正式图谱差异计算；AI 重新分析只产生新草稿/差异，不触碰正式图谱。</li>
 * </ul>
 */
@Service
public class PaperGraphReviewService {

    public static final String SCOPE_DRAFT = "DRAFT";
    public static final String SCOPE_FORMAL = "FORMAL";
    public static final String DRAFT_READY = "DRAFT";
    public static final String DRAFT_GENERATING = "GENERATING";
    public static final String DRAFT_FAILED = "FAILED";
    public static final String DRAFT_APPROVED = "APPROVED";
    public static final String FORMAL_ACTIVE = "ACTIVE";

    private static final int MAX_TITLE = 255;
    private static final int MAX_SUMMARY = 1000;
    private static final int MAX_DESCRIPTION = 1000;
    private static final int MAX_EVIDENCE_TEXT = 4000;
    private static final int MAX_SECTION = 255;
    private static final int MAX_NOTE = 500;

    private final ProjectAccessGuard accessGuard;
    private final PaperService paperService;
    private final PaperGraphDraftMapper draftMapper;
    private final PaperGraphNodeMapper nodeMapper;
    private final PaperGraphRelationMapper relationMapper;
    private final PaperGraphEvidenceMapper evidenceMapper;
    private final PaperGraphFormalMapper formalMapper;
    private final PaperGraphFormalNodeMapper formalNodeMapper;
    private final PaperGraphFormalRelationMapper formalRelationMapper;
    private final PaperGraphFormalEvidenceMapper formalEvidenceMapper;
    private final PaperGraphChangeLogMapper changeLogMapper;
    private final AuditService auditService;
    private final com.researchos.projectgraph.service.ProjectGraphUpdateService projectGraphUpdateService;
    private final com.researchos.crosspaper.CrossPaperMatchService crossPaperMatchService;

    public PaperGraphReviewService(ProjectAccessGuard accessGuard, PaperService paperService,
                                   PaperGraphDraftMapper draftMapper, PaperGraphNodeMapper nodeMapper,
                                   PaperGraphRelationMapper relationMapper,
                                   PaperGraphEvidenceMapper evidenceMapper,
                                   PaperGraphFormalMapper formalMapper,
                                   PaperGraphFormalNodeMapper formalNodeMapper,
                                   PaperGraphFormalRelationMapper formalRelationMapper,
                                   PaperGraphFormalEvidenceMapper formalEvidenceMapper,
                                   PaperGraphChangeLogMapper changeLogMapper,
                                   AuditService auditService,
                                   com.researchos.projectgraph.service.ProjectGraphUpdateService projectGraphUpdateService,
                                   com.researchos.crosspaper.CrossPaperMatchService crossPaperMatchService) {
        this.accessGuard = accessGuard;
        this.paperService = paperService;
        this.draftMapper = draftMapper;
        this.nodeMapper = nodeMapper;
        this.relationMapper = relationMapper;
        this.evidenceMapper = evidenceMapper;
        this.formalMapper = formalMapper;
        this.formalNodeMapper = formalNodeMapper;
        this.formalRelationMapper = formalRelationMapper;
        this.formalEvidenceMapper = formalEvidenceMapper;
        this.changeLogMapper = changeLogMapper;
        this.auditService = auditService;
        this.projectGraphUpdateService = projectGraphUpdateService;
        this.crossPaperMatchService = crossPaperMatchService;
    }

    // ------------------------------------------------------------------ 查询

    public List<PaperGraphDraftSummaryResponse> listDrafts(Long projectId, Long paperId,
                                                           Long userId, String roleCode) {
        requirePaperInProject(projectId, paperId, userId, roleCode);
        List<PaperGraphDraft> drafts = draftMapper.selectList(new LambdaQueryWrapper<PaperGraphDraft>()
                .eq(PaperGraphDraft::getProjectId, projectId)
                .eq(PaperGraphDraft::getPaperId, paperId)
                .eq(PaperGraphDraft::getDeleted, 0L)
                .orderByDesc(PaperGraphDraft::getId));
        List<PaperGraphDraftSummaryResponse> result = new ArrayList<>();
        for (PaperGraphDraft draft : drafts) {
            result.add(new PaperGraphDraftSummaryResponse(draft.getId(), draft.getProjectId(),
                    draft.getPaperId(), draft.getTaskId(), draft.getStatus(), draft.getCurrentStage(),
                    draft.getModelName(), isTrue(draft.getEditedByUser()), draft.getApprovedFormalId(),
                    draft.getApprovedBy(), draft.getApprovedAt(), draft.getCreatedAt(), draft.getUpdatedAt(),
                    (int) countDraftNodes(draft.getId()), (int) countDraftRelations(draft.getId()),
                    (int) countDraftEvidence(draft.getId())));
        }
        return result;
    }

    public PaperGraphDetailResponse latestDraft(Long projectId, Long paperId,
                                                Long userId, String roleCode) {
        requirePaperInProject(projectId, paperId, userId, roleCode);
        List<PaperGraphDraft> drafts = draftMapper.selectList(new LambdaQueryWrapper<PaperGraphDraft>()
                .eq(PaperGraphDraft::getProjectId, projectId)
                .eq(PaperGraphDraft::getPaperId, paperId)
                .eq(PaperGraphDraft::getDeleted, 0L)
                .orderByDesc(PaperGraphDraft::getId)
                .last("LIMIT 1"));
        return drafts.isEmpty() ? null : draftDetail(drafts.get(0));
    }

    public PaperGraphDetailResponse getDraftDetail(Long projectId, Long draftId,
                                                   Long userId, String roleCode) {
        return draftDetail(requireDraft(projectId, draftId, userId, roleCode));
    }

    public PaperGraphValidationResponse validateDraft(Long projectId, Long draftId,
                                                      Long userId, String roleCode) {
        PaperGraphDraft draft = requireDraft(projectId, draftId, userId, roleCode);
        return PaperGraphReviewValidator.validate(draftSnapshot(draft.getId())).toResponse();
    }

    public PaperGraphDetailResponse getFormal(Long projectId, Long paperId,
                                              Long userId, String roleCode) {
        requirePaperInProject(projectId, paperId, userId, roleCode);
        PaperGraphFormal formal = findFormal(projectId, paperId);
        return formal == null ? null : formalDetail(formal);
    }

    public List<PaperGraphChangeLogResponse> listFormalChanges(Long projectId, Long paperId,
                                                               Long userId, String roleCode,
                                                               int limit) {
        requirePaperInProject(projectId, paperId, userId, roleCode);
        int safeLimit = Math.min(Math.max(limit, 1), 500);
        List<PaperGraphChangeLog> rows = changeLogMapper.selectList(
                new LambdaQueryWrapper<PaperGraphChangeLog>()
                        .eq(PaperGraphChangeLog::getProjectId, projectId)
                        .eq(PaperGraphChangeLog::getPaperId, paperId)
                        .eq(PaperGraphChangeLog::getTargetScope, SCOPE_FORMAL)
                        .eq(PaperGraphChangeLog::getDeleted, 0L)
                        .orderByDesc(PaperGraphChangeLog::getId)
                        .last("LIMIT " + safeLimit));
        return rows.stream().map(this::toChangeResponse).toList();
    }

    public PaperGraphDiffResponse diffDraftWithFormal(Long projectId, Long draftId,
                                                      Long userId, String roleCode) {
        PaperGraphDraft draft = requireDraft(projectId, draftId, userId, roleCode);
        PaperGraphFormal formal = findFormal(projectId, draft.getPaperId());
        Snapshot draftSnapshot = draftSnapshot(draft.getId());
        Snapshot formalSnapshot = formal == null ? Snapshot.empty() : formalSnapshot(formal.getId());
        return PaperGraphDiff.diff(formalSnapshot, draftSnapshot, formal != null, draftId,
                formal == null ? null : formal.getId());
    }

    // ------------------------------------------------------------------ 草稿编辑：节点

    @Transactional(rollbackFor = Exception.class)
    public NodeItem createDraftNode(Long projectId, Long draftId, Long userId, String roleCode,
                                    PaperGraphNodeRequest request) {
        PaperGraphDraft draft = requireEditableDraft(projectId, draftId, userId, roleCode);
        List<NodeRef> refs = draftNodeRefs(draftId);
        NodePlan plan = planNewNode(request, refs);
        PaperGraphNode entity = new PaperGraphNode();
        entity.setDraftId(draft.getId());
        entity.setProjectId(draft.getProjectId());
        entity.setPaperId(draft.getPaperId());
        entity.setParentId(plan.parentId());
        entity.setBoard(plan.board());
        applyPlanToDraftNode(entity, plan);
        entity.setCreatedBy(userId);
        entity.setUpdatedBy(userId);
        nodeMapper.insert(entity);
        insertDraftHierarchyRelation(draft, plan.parentId(), entity.getId(), userId);
        touchDraft(draft, userId);
        logChange(draft.getProjectId(), draft.getPaperId(), draft.getId(), null, SCOPE_DRAFT,
                "NODE", entity.getId(), "CREATE", "新增草稿节点：" + truncate(entity.getTitle(), 80),
                null, nodeState(entity), userId);
        return toNodeItem(entity, null);
    }

    @Transactional(rollbackFor = Exception.class)
    public NodeItem updateDraftNode(Long projectId, Long draftId, Long nodeId, Long userId,
                                    String roleCode, PaperGraphNodeRequest request) {
        PaperGraphDraft draft = requireEditableDraft(projectId, draftId, userId, roleCode);
        PaperGraphNode node = requireDraftNode(draftId, nodeId);
        Map<String, Object> before = nodeState(node);
        NodeRef current = toNodeRef(node.getId(), node.getParentId(), node.getBoard(),
                node.getKnowledgeType(), node.getTitle());
        NodePlan plan = planNodeUpdate(current, node.getSummary(), node.getContent(),
                node.getClaimNature(), node.getMethodNature(), node.getAttributesJson(),
                node.getNeedsConfirmation(), node.getSortOrder(), request, draftNodeRefs(draftId));
        applyPlanToDraftNode(node, plan);
        node.setUpdatedBy(userId);
        nodeMapper.updateById(node);
        if (plan.parentChanged()) {
            syncDraftHierarchy(draft, node.getId(), plan.parentId(), userId);
        }
        touchDraft(draft, userId);
        logChange(draft.getProjectId(), draft.getPaperId(), draft.getId(), null, SCOPE_DRAFT,
                "NODE", node.getId(), "UPDATE", "修改草稿节点：" + truncate(node.getTitle(), 80),
                before, nodeState(node), userId);
        return toNodeItem(node, null);
    }

    @Transactional(rollbackFor = Exception.class)
    public List<Long> deleteDraftNode(Long projectId, Long draftId, Long nodeId, Long userId,
                                      String roleCode) {
        PaperGraphDraft draft = requireEditableDraft(projectId, draftId, userId, roleCode);
        PaperGraphNode node = requireDraftNode(draftId, nodeId);
        if (isFixedNode(node.getKnowledgeType())) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "中心论文与四个一级板块节点不可删除");
        }
        Map<String, Object> before = nodeState(node);
        List<Long> deletedIds = cascadeDeleteDraftNode(draft, node, userId);
        touchDraft(draft, userId);
        logChange(draft.getProjectId(), draft.getPaperId(), draft.getId(), null, SCOPE_DRAFT,
                "NODE", node.getId(), "DELETE",
                "删除草稿节点「" + truncate(node.getTitle(), 60) + "」及其子树，共 " + deletedIds.size() + " 个节点",
                before, Map.of("deletedNodeIds", deletedIds), userId);
        return deletedIds;
    }

    // ------------------------------------------------------------------ 草稿编辑：关系

    @Transactional(rollbackFor = Exception.class)
    public RelationItem createDraftRelation(Long projectId, Long draftId, Long userId,
                                            String roleCode, PaperGraphRelationRequest request) {
        PaperGraphDraft draft = requireEditableDraft(projectId, draftId, userId, roleCode);
        RelationPlan plan = planNewRelation(request, draftNodeRefs(draftId));
        ensureNoDuplicateDraftRelation(draftId, null, plan.sourceNodeId(), plan.targetNodeId(),
                plan.relationType());
        PaperGraphRelation entity = new PaperGraphRelation();
        entity.setDraftId(draft.getId());
        entity.setProjectId(draft.getProjectId());
        entity.setPaperId(draft.getPaperId());
        applyNewRelationPlan(entity, plan);
        entity.setCreatedBy(userId);
        entity.setUpdatedBy(userId);
        relationMapper.insert(entity);
        for (EvidenceFields fields : plan.evidence()) {
            insertDraftEvidence(draft, null, entity.getId(), fields, userId);
        }
        touchDraft(draft, userId);
        logChange(draft.getProjectId(), draft.getPaperId(), draft.getId(), null, SCOPE_DRAFT,
                "RELATION", entity.getId(), "CREATE",
                "新增草稿语义关联：" + truncate(entity.getLabel() + " / " + entity.getDescription(), 100),
                null, relationState(entity), userId);
        return toRelationItem(entity);
    }

    @Transactional(rollbackFor = Exception.class)
    public RelationItem updateDraftRelation(Long projectId, Long draftId, Long relationId,
                                            Long userId, String roleCode,
                                            PaperGraphRelationRequest request) {
        PaperGraphDraft draft = requireEditableDraft(projectId, draftId, userId, roleCode);
        PaperGraphRelation relation = requireDraftRelation(draftId, relationId);
        if (!KnowledgeRelationTypes.Category.SEMANTIC.name().equals(relation.getRelationKind())) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                    "层级归属关系由节点父子结构自动维护，不能直接修改");
        }
        Map<String, Object> before = relationState(relation);
        RelationPlan plan = planRelationUpdate(request, relation.getSourceNodeId(),
                relation.getTargetNodeId(), relation.getRelationType(), relation.getDescription(),
                relation.getEvidenceNature(), relation.getConfidence(), relation.getNeedsConfirmation(),
                draftNodeRefs(draftId));
        ensureNoDuplicateDraftRelation(draftId, relationId, plan.sourceNodeId(), plan.targetNodeId(),
                plan.relationType());
        relation.setSourceNodeId(plan.sourceNodeId());
        relation.setTargetNodeId(plan.targetNodeId());
        relation.setRelationType(plan.relationType());
        relation.setLabel(KnowledgeRelationTypes.labelOf(plan.relationType(),
                KnowledgeRelationTypes.MODEL_CONTROLLED));
        relation.setDescription(plan.description());
        relation.setEvidenceNature(plan.evidenceNature());
        relation.setConfidence(plan.confidence());
        relation.setNeedsConfirmation(plan.needsConfirmation());
        relation.setUpdatedBy(userId);
        relationMapper.updateById(relation);
        touchDraft(draft, userId);
        logChange(draft.getProjectId(), draft.getPaperId(), draft.getId(), null, SCOPE_DRAFT,
                "RELATION", relation.getId(), "UPDATE",
                "修改草稿语义关联：" + truncate(relation.getLabel(), 40),
                before, relationState(relation), userId);
        return toRelationItem(relation);
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteDraftRelation(Long projectId, Long draftId, Long relationId,
                                    Long userId, String roleCode) {
        PaperGraphDraft draft = requireEditableDraft(projectId, draftId, userId, roleCode);
        PaperGraphRelation relation = requireDraftRelation(draftId, relationId);
        if (!KnowledgeRelationTypes.Category.SEMANTIC.name().equals(relation.getRelationKind())) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                    "层级归属关系由节点父子结构自动维护，不能直接删除");
        }
        Map<String, Object> before = relationState(relation);
        relationMapper.update(null, new LambdaUpdateWrapper<PaperGraphRelation>()
                .eq(PaperGraphRelation::getId, relationId)
                .setSql("deleted = id"));
        evidenceMapper.update(null, new LambdaUpdateWrapper<PaperGraphEvidence>()
                .eq(PaperGraphEvidence::getDraftId, draftId)
                .eq(PaperGraphEvidence::getRelationId, relationId)
                .eq(PaperGraphEvidence::getDeleted, 0L)
                .setSql("deleted = id"));
        touchDraft(draft, userId);
        logChange(draft.getProjectId(), draft.getPaperId(), draft.getId(), null, SCOPE_DRAFT,
                "RELATION", relationId, "DELETE",
                "删除草稿语义关联：" + truncate(relation.getLabel(), 40), before, null, userId);
    }

    // ------------------------------------------------------------------ 草稿编辑：证据

    @Transactional(rollbackFor = Exception.class)
    public EvidenceItem createDraftEvidence(Long projectId, Long draftId, Long userId,
                                            String roleCode, PaperGraphEvidenceRequest request) {
        PaperGraphDraft draft = requireEditableDraft(projectId, draftId, userId, roleCode);
        if (request == null) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "证据请求不能为空");
        }
        checkEvidenceTargets(draftId, request.nodeId(), request.relationId());
        EvidenceFields fields = normalizeNewEvidence(request);
        PaperGraphEvidence entity = insertDraftEvidence(draft, request.nodeId(), request.relationId(),
                fields, userId);
        touchDraft(draft, userId);
        logChange(draft.getProjectId(), draft.getPaperId(), draft.getId(), null, SCOPE_DRAFT,
                "EVIDENCE", entity.getId(), "CREATE", "新增草稿证据",
                null, evidenceState(entity), userId);
        return toEvidenceItem(entity);
    }

    @Transactional(rollbackFor = Exception.class)
    public EvidenceItem updateDraftEvidence(Long projectId, Long draftId, Long evidenceId,
                                            Long userId, String roleCode,
                                            PaperGraphEvidenceRequest request) {
        PaperGraphDraft draft = requireEditableDraft(projectId, draftId, userId, roleCode);
        PaperGraphEvidence evidence = requireDraftEvidence(draftId, evidenceId);
        Map<String, Object> before = evidenceState(evidence);
        EvidenceFields fields = mergeEvidenceUpdate(evidence.getEvidenceNature(),
                evidence.getSourceKind(), evidence.getChunkId(), evidence.getPageNumber(),
                evidence.getSection(), evidence.getEvidenceText(), evidence.getReasoning(),
                evidence.getEvidenceLevel(), evidence.getNeedsConfirmation(), request);
        applyEvidenceFieldsToDraft(evidence, fields);
        evidence.setUpdatedBy(userId);
        evidenceMapper.updateById(evidence);
        touchDraft(draft, userId);
        logChange(draft.getProjectId(), draft.getPaperId(), draft.getId(), null, SCOPE_DRAFT,
                "EVIDENCE", evidenceId, "UPDATE", "修改草稿证据", before, evidenceState(evidence), userId);
        return toEvidenceItem(evidence);
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteDraftEvidence(Long projectId, Long draftId, Long evidenceId,
                                    Long userId, String roleCode) {
        PaperGraphDraft draft = requireEditableDraft(projectId, draftId, userId, roleCode);
        PaperGraphEvidence evidence = requireDraftEvidence(draftId, evidenceId);
        if (evidence.getRelationId() != null) {
            PaperGraphRelation relation = relationMapper.selectById(evidence.getRelationId());
            if (relation != null && KnowledgeRelationTypes.Category.SEMANTIC.name()
                    .equals(relation.getRelationKind())) {
                long remaining = countRelationEvidenceDraft(draftId, evidence.getRelationId(), evidenceId);
                if (remaining == 0) {
                    throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                            "重要语义关联必须保留至少一条证据，不能删除唯一证据");
                }
            }
        }
        Map<String, Object> before = evidenceState(evidence);
        evidenceMapper.update(null, new LambdaUpdateWrapper<PaperGraphEvidence>()
                .eq(PaperGraphEvidence::getId, evidenceId).setSql("deleted = id"));
        touchDraft(draft, userId);
        logChange(draft.getProjectId(), draft.getPaperId(), draft.getId(), null, SCOPE_DRAFT,
                "EVIDENCE", evidenceId, "DELETE", "删除草稿证据", before, null, userId);
    }

    // ------------------------------------------------------------------ 整图审核通过

    @Transactional(rollbackFor = Exception.class)
    public PaperGraphDetailResponse approveDraft(Long projectId, Long draftId, Long userId,
                                                 String roleCode, String note) {
        PaperGraphDraft draft = requireDraft(projectId, draftId, userId, roleCode);
        if (!DRAFT_READY.equals(draft.getStatus())) {
            if (DRAFT_APPROVED.equals(draft.getStatus())) {
                throw new BusinessException(ResultCode.STATE_CONFLICT, "该草稿已审核通过，请编辑正式图谱或等待新的解析草稿");
            }
            throw new BusinessException(ResultCode.STATE_CONFLICT, "仅待审核的整图草稿可以通过审核");
        }
        Snapshot draftSnapshot = draftSnapshot(draftId);
        PaperGraphReviewValidator.Result validation = PaperGraphReviewValidator.validate(draftSnapshot);
        if (!validation.valid()) {
            String first = validation.errors().isEmpty() ? "整图校验未通过" : validation.errors().get(0);
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                    "整图审核未通过（" + validation.errors().size() + " 项问题）：" + first);
        }

        PaperGraphFormal existing = findFormal(projectId, draft.getPaperId());
        Snapshot previousFormal = existing == null ? Snapshot.empty() : formalSnapshot(existing.getId());
        PaperGraphDiffResponse diff = PaperGraphDiff.diff(previousFormal, draftSnapshot,
                existing != null, draftId, existing == null ? null : existing.getId());
        Integer previousRevision = existing == null ? null : existing.getRevision();
        Long previousApprovedDraftId = existing == null ? null : existing.getApprovedDraftId();

        List<PaperGraphNode> draftNodes = draftNodes(draftId);
        List<PaperGraphRelation> draftRelations = draftRelations(draftId);
        List<PaperGraphEvidence> draftEvidences = draftEvidence(draftId);
        int pendingCleared = countPendingConfirmation(draftNodes, draftRelations, draftEvidences);

        LocalDateTime now = LocalDateTime.now();
        PaperGraphFormal formal;
        if (existing == null) {
            formal = new PaperGraphFormal();
            formal.setProjectId(projectId);
            formal.setPaperId(draft.getPaperId());
            formal.setApprovedDraftId(draftId);
            formal.setRevision(1);
            formal.setStatus(FORMAL_ACTIVE);
            formal.setApprovedBy(userId);
            formal.setApprovedAt(now);
            formal.setCreatedBy(userId);
            formal.setUpdatedBy(userId);
            formalMapper.insert(formal);
        } else {
            formal = existing;
            softDeleteFormalChildren(existing.getId());
            formal.setApprovedDraftId(draftId);
            formal.setRevision((existing.getRevision() == null ? 1 : existing.getRevision()) + 1);
            formal.setApprovedBy(userId);
            formal.setApprovedAt(now);
            formal.setUpdatedBy(userId);
            formalMapper.updateById(formal);
        }
        copyDraftToFormal(formal, draft, draftNodes, draftRelations, draftEvidences, userId);

        draftMapper.update(null, new LambdaUpdateWrapper<PaperGraphDraft>()
                .eq(PaperGraphDraft::getId, draftId)
                .set(PaperGraphDraft::getStatus, DRAFT_APPROVED)
                .set(PaperGraphDraft::getApprovedFormalId, formal.getId())
                .set(PaperGraphDraft::getApprovedAt, now)
                .set(PaperGraphDraft::getApprovedBy, userId)
                .set(PaperGraphDraft::getUpdatedBy, userId));

        Map<String, Object> before = existing == null ? null : Map.of(
                "formalId", existing.getId(),
                "revision", previousRevision,
                "approvedDraftId", previousApprovedDraftId == null ? "" : previousApprovedDraftId,
                "nodeCount", previousFormal.nodes().size(),
                "relationCount", previousFormal.relations().size(),
                "evidenceCount", previousFormal.evidence().size());
        Map<String, Object> after = new LinkedHashMap<>();
        after.put("formalId", formal.getId());
        after.put("revision", formal.getRevision());
        after.put("approvedDraftId", draftId);
        after.put("nodeCount", draftNodes.size());
        after.put("relationCount", draftRelations.size());
        after.put("evidenceCount", draftEvidences.size());
        after.put("pendingCleared", pendingCleared);
        after.put("diff", diff);
        String baseSummary = note == null || note.isBlank()
                ? "整图审核通过，生成正式图谱（修订 " + formal.getRevision() + "）"
                : note.trim();
        String summary = pendingCleared > 0
                ? truncate(baseSummary + "；清除 " + pendingCleared + " 项待确认标注", MAX_NOTE)
                : truncate(baseSummary, MAX_NOTE);
        logChange(projectId, draft.getPaperId(), draftId, formal.getId(), SCOPE_FORMAL,
                "GRAPH", formal.getId(), "APPROVE", summary, before, after, userId);

        Map<String, Object> auditDetail = new LinkedHashMap<>();
        auditDetail.put("draftId", draftId);
        auditDetail.put("formalId", formal.getId());
        auditDetail.put("revision", formal.getRevision());
        auditDetail.put("paperId", draft.getPaperId());
        auditDetail.put("nodeCount", draftNodes.size());
        auditDetail.put("relationCount", draftRelations.size());
        auditDetail.put("evidenceCount", draftEvidences.size());
        auditDetail.put("pendingCleared", pendingCleared);
        auditService.record(userId, "PAPER_GRAPH_APPROVE", "PROJECT", projectId, auditDetail);
        projectGraphUpdateService.onFormalApproved(projectId, draft.getPaperId());
        // 单篇正式图谱达到可用状态后自动触发跨论文知识关联增量匹配（失败不影响审核主流程）
        crossPaperMatchService.triggerForPaper(projectId, draft.getPaperId(), userId);

        PaperGraphFormal refreshed = formalMapper.selectById(formal.getId());
        return formalDetail(refreshed);
    }

    private void copyDraftToFormal(PaperGraphFormal formal, PaperGraphDraft draft,
                                   List<PaperGraphNode> nodes, List<PaperGraphRelation> relations,
                                   List<PaperGraphEvidence> evidences, Long userId) {
        Map<Long, Long> nodeIdMap = new LinkedHashMap<>();
        for (PaperGraphNode node : nodes) {
            PaperGraphFormalNode copy = new PaperGraphFormalNode();
            copy.setFormalId(formal.getId());
            copy.setProjectId(draft.getProjectId());
            copy.setPaperId(draft.getPaperId());
            copy.setOriginNodeId(node.getId());
            copy.setParentId(null);
            copy.setBoard(node.getBoard());
            copy.setKnowledgeType(node.getKnowledgeType());
            copy.setTitle(node.getTitle());
            copy.setSummary(node.getSummary());
            copy.setContent(node.getContent());
            copy.setClaimNature(node.getClaimNature());
            copy.setMethodNature(node.getMethodNature());
            copy.setAttributesJson(node.getAttributesJson());
            copy.setConfidence(node.getConfidence());
            copy.setNeedsConfirmation(0);
            copy.setSortOrder(node.getSortOrder() == null ? 0 : node.getSortOrder());
            copy.setCreatedBy(userId);
            copy.setUpdatedBy(userId);
            formalNodeMapper.insert(copy);
            nodeIdMap.put(node.getId(), copy.getId());
        }
        for (PaperGraphNode node : nodes) {
            Long newId = nodeIdMap.get(node.getId());
            if (newId == null || node.getParentId() == null) {
                continue;
            }
            Long newParentId = nodeIdMap.get(node.getParentId());
            if (newParentId != null) {
                formalNodeMapper.update(null, new LambdaUpdateWrapper<PaperGraphFormalNode>()
                        .eq(PaperGraphFormalNode::getId, newId)
                        .set(PaperGraphFormalNode::getParentId, newParentId));
            }
        }
        Map<Long, Long> relationIdMap = new LinkedHashMap<>();
        for (PaperGraphRelation relation : relations) {
            Long newSource = nodeIdMap.get(relation.getSourceNodeId());
            Long newTarget = nodeIdMap.get(relation.getTargetNodeId());
            if (newSource == null || newTarget == null || newSource.equals(newTarget)) {
                continue;
            }
            PaperGraphFormalRelation copy = new PaperGraphFormalRelation();
            copy.setFormalId(formal.getId());
            copy.setProjectId(draft.getProjectId());
            copy.setPaperId(draft.getPaperId());
            copy.setOriginRelationId(relation.getId());
            copy.setSourceNodeId(newSource);
            copy.setTargetNodeId(newTarget);
            copy.setRelationKind(relation.getRelationKind());
            copy.setRelationType(relation.getRelationType());
            copy.setLabel(relation.getLabel());
            copy.setDescription(relation.getDescription());
            copy.setEvidenceNature(relation.getEvidenceNature());
            copy.setConfidence(relation.getConfidence());
            copy.setNeedsConfirmation(0);
            copy.setCreatedBy(userId);
            copy.setUpdatedBy(userId);
            formalRelationMapper.insert(copy);
            relationIdMap.put(relation.getId(), copy.getId());
        }
        for (PaperGraphEvidence evidence : evidences) {
            Long newNode = evidence.getNodeId() == null ? null : nodeIdMap.get(evidence.getNodeId());
            Long newRelation = evidence.getRelationId() == null ? null : relationIdMap.get(evidence.getRelationId());
            if ((evidence.getNodeId() != null && newNode == null)
                    || (evidence.getRelationId() != null && newRelation == null)
                    || (newNode == null && newRelation == null)) {
                continue;
            }
            PaperGraphFormalEvidence copy = new PaperGraphFormalEvidence();
            copy.setFormalId(formal.getId());
            copy.setProjectId(draft.getProjectId());
            copy.setPaperId(draft.getPaperId());
            copy.setOriginEvidenceId(evidence.getId());
            copy.setNodeId(newNode);
            copy.setRelationId(newRelation);
            copy.setEvidenceNature(evidence.getEvidenceNature());
            copy.setSourceKind(evidence.getSourceKind());
            copy.setChunkId(evidence.getChunkId());
            copy.setPageNumber(evidence.getPageNumber());
            copy.setSection(evidence.getSection());
            copy.setEvidenceText(evidence.getEvidenceText());
            copy.setReasoning(evidence.getReasoning());
            copy.setEvidenceLevel(evidence.getEvidenceLevel());
            copy.setNeedsConfirmation(0);
            copy.setUpdatedBy(userId);
            formalEvidenceMapper.insert(copy);
        }
    }

    private int countPendingConfirmation(List<PaperGraphNode> nodes,
                                         List<PaperGraphRelation> relations,
                                         List<PaperGraphEvidence> evidences) {
        int count = 0;
        for (PaperGraphNode node : nodes) {
            if (isTrue(node.getNeedsConfirmation())) {
                count++;
            }
        }
        for (PaperGraphRelation relation : relations) {
            if (isTrue(relation.getNeedsConfirmation())) {
                count++;
            }
        }
        for (PaperGraphEvidence evidence : evidences) {
            if (isTrue(evidence.getNeedsConfirmation())) {
                count++;
            }
        }
        return count;
    }

    private void softDeleteFormalChildren(Long formalId) {
        formalNodeMapper.update(null, new LambdaUpdateWrapper<PaperGraphFormalNode>()
                .eq(PaperGraphFormalNode::getFormalId, formalId)
                .eq(PaperGraphFormalNode::getDeleted, 0L)
                .setSql("deleted = id"));
        formalRelationMapper.update(null, new LambdaUpdateWrapper<PaperGraphFormalRelation>()
                .eq(PaperGraphFormalRelation::getFormalId, formalId)
                .eq(PaperGraphFormalRelation::getDeleted, 0L)
                .setSql("deleted = id"));
        formalEvidenceMapper.update(null, new LambdaUpdateWrapper<PaperGraphFormalEvidence>()
                .eq(PaperGraphFormalEvidence::getFormalId, formalId)
                .eq(PaperGraphFormalEvidence::getDeleted, 0L)
                .setSql("deleted = id"));
    }

    // ------------------------------------------------------------------ 正式图谱编辑：节点

    @Transactional(rollbackFor = Exception.class)
    public NodeItem createFormalNode(Long projectId, Long paperId, Long userId, String roleCode,
                                     PaperGraphNodeRequest request) {
        PaperGraphFormal formal = requireFormal(projectId, paperId, userId, roleCode);
        List<NodeRef> refs = formalNodeRefs(formal.getId());
        NodePlan plan = planNewNode(request, refs);
        PaperGraphFormalNode entity = new PaperGraphFormalNode();
        entity.setFormalId(formal.getId());
        entity.setProjectId(formal.getProjectId());
        entity.setPaperId(formal.getPaperId());
        entity.setParentId(plan.parentId());
        entity.setBoard(plan.board());
        applyPlanToFormalNode(entity, plan);
        entity.setCreatedBy(userId);
        entity.setUpdatedBy(userId);
        formalNodeMapper.insert(entity);
        insertFormalHierarchyRelation(formal, plan.parentId(), entity.getId(), userId);
        touchFormal(formal, userId);
        logChange(formal.getProjectId(), formal.getPaperId(), null, formal.getId(), SCOPE_FORMAL,
                "NODE", entity.getId(), "CREATE", "新增正式图谱节点：" + truncate(entity.getTitle(), 80),
                null, formalNodeState(entity), userId);
        return toNodeItem(entity, entity.getOriginNodeId());
    }

    @Transactional(rollbackFor = Exception.class)
    public NodeItem updateFormalNode(Long projectId, Long paperId, Long nodeId, Long userId,
                                     String roleCode, PaperGraphNodeRequest request) {
        PaperGraphFormal formal = requireFormal(projectId, paperId, userId, roleCode);
        PaperGraphFormalNode node = requireFormalNode(formal.getId(), nodeId);
        Map<String, Object> before = formalNodeState(node);
        NodeRef current = toNodeRef(node.getId(), node.getParentId(), node.getBoard(),
                node.getKnowledgeType(), node.getTitle());
        NodePlan plan = planNodeUpdate(current, node.getSummary(), node.getContent(),
                node.getClaimNature(), node.getMethodNature(), node.getAttributesJson(),
                node.getNeedsConfirmation(), node.getSortOrder(), request, formalNodeRefs(formal.getId()));
        applyPlanToFormalNode(node, plan);
        node.setUpdatedBy(userId);
        formalNodeMapper.updateById(node);
        if (plan.parentChanged()) {
            syncFormalHierarchy(formal, node.getId(), plan.parentId(), userId);
        }
        touchFormal(formal, userId);
        logChange(formal.getProjectId(), formal.getPaperId(), null, formal.getId(), SCOPE_FORMAL,
                "NODE", node.getId(), "UPDATE", "修改正式图谱节点：" + truncate(node.getTitle(), 80),
                before, formalNodeState(node), userId);
        return toNodeItem(node, node.getOriginNodeId());
    }

    @Transactional(rollbackFor = Exception.class)
    public List<Long> deleteFormalNode(Long projectId, Long paperId, Long nodeId, Long userId,
                                       String roleCode) {
        PaperGraphFormal formal = requireFormal(projectId, paperId, userId, roleCode);
        PaperGraphFormalNode node = requireFormalNode(formal.getId(), nodeId);
        if (isFixedNode(node.getKnowledgeType())) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "中心论文与四个一级板块节点不可删除");
        }
        Map<String, Object> before = formalNodeState(node);
        List<Long> deletedIds = cascadeDeleteFormalNode(formal, node, userId);
        touchFormal(formal, userId);
        logChange(formal.getProjectId(), formal.getPaperId(), null, formal.getId(), SCOPE_FORMAL,
                "NODE", node.getId(), "DELETE",
                "删除正式图谱节点「" + truncate(node.getTitle(), 60) + "」及其子树，共 " + deletedIds.size() + " 个节点",
                before, Map.of("deletedNodeIds", deletedIds), userId);
        return deletedIds;
    }

    // ------------------------------------------------------------------ 正式图谱编辑：关系

    @Transactional(rollbackFor = Exception.class)
    public RelationItem createFormalRelation(Long projectId, Long paperId, Long userId,
                                             String roleCode, PaperGraphRelationRequest request) {
        PaperGraphFormal formal = requireFormal(projectId, paperId, userId, roleCode);
        RelationPlan plan = planNewRelation(request, formalNodeRefs(formal.getId()));
        ensureNoDuplicateFormalRelation(formal.getId(), null, plan.sourceNodeId(), plan.targetNodeId(),
                plan.relationType());
        PaperGraphFormalRelation entity = new PaperGraphFormalRelation();
        entity.setFormalId(formal.getId());
        entity.setProjectId(formal.getProjectId());
        entity.setPaperId(formal.getPaperId());
        applyNewFormalRelationPlan(entity, plan);
        entity.setCreatedBy(userId);
        entity.setUpdatedBy(userId);
        formalRelationMapper.insert(entity);
        for (EvidenceFields fields : plan.evidence()) {
            insertFormalEvidence(formal, null, entity.getId(), fields, userId);
        }
        touchFormal(formal, userId);
        logChange(formal.getProjectId(), formal.getPaperId(), null, formal.getId(), SCOPE_FORMAL,
                "RELATION", entity.getId(), "CREATE",
                "新增正式图谱语义关联：" + truncate(entity.getLabel() + " / " + entity.getDescription(), 100),
                null, formalRelationState(entity), userId);
        return toRelationItem(entity);
    }

    @Transactional(rollbackFor = Exception.class)
    public RelationItem updateFormalRelation(Long projectId, Long paperId, Long relationId,
                                             Long userId, String roleCode,
                                             PaperGraphRelationRequest request) {
        PaperGraphFormal formal = requireFormal(projectId, paperId, userId, roleCode);
        PaperGraphFormalRelation relation = requireFormalRelation(formal.getId(), relationId);
        if (!KnowledgeRelationTypes.Category.SEMANTIC.name().equals(relation.getRelationKind())) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                    "层级归属关系由节点父子结构自动维护，不能直接修改");
        }
        Map<String, Object> before = formalRelationState(relation);
        RelationPlan plan = planRelationUpdate(request, relation.getSourceNodeId(),
                relation.getTargetNodeId(), relation.getRelationType(), relation.getDescription(),
                relation.getEvidenceNature(), relation.getConfidence(), relation.getNeedsConfirmation(),
                formalNodeRefs(formal.getId()));
        ensureNoDuplicateFormalRelation(formal.getId(), relationId, plan.sourceNodeId(),
                plan.targetNodeId(), plan.relationType());
        relation.setSourceNodeId(plan.sourceNodeId());
        relation.setTargetNodeId(plan.targetNodeId());
        relation.setRelationType(plan.relationType());
        relation.setLabel(KnowledgeRelationTypes.labelOf(plan.relationType(),
                KnowledgeRelationTypes.MODEL_CONTROLLED));
        relation.setDescription(plan.description());
        relation.setEvidenceNature(plan.evidenceNature());
        relation.setConfidence(plan.confidence());
        relation.setNeedsConfirmation(0);
        relation.setUpdatedBy(userId);
        formalRelationMapper.updateById(relation);
        touchFormal(formal, userId);
        logChange(formal.getProjectId(), formal.getPaperId(), null, formal.getId(), SCOPE_FORMAL,
                "RELATION", relation.getId(), "UPDATE",
                "修改正式图谱语义关联：" + truncate(relation.getLabel(), 40),
                before, formalRelationState(relation), userId);
        return toRelationItem(relation);
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteFormalRelation(Long projectId, Long paperId, Long relationId,
                                     Long userId, String roleCode) {
        PaperGraphFormal formal = requireFormal(projectId, paperId, userId, roleCode);
        PaperGraphFormalRelation relation = requireFormalRelation(formal.getId(), relationId);
        if (!KnowledgeRelationTypes.Category.SEMANTIC.name().equals(relation.getRelationKind())) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                    "层级归属关系由节点父子结构自动维护，不能直接删除");
        }
        Map<String, Object> before = formalRelationState(relation);
        formalRelationMapper.update(null, new LambdaUpdateWrapper<PaperGraphFormalRelation>()
                .eq(PaperGraphFormalRelation::getId, relationId).setSql("deleted = id"));
        formalEvidenceMapper.update(null, new LambdaUpdateWrapper<PaperGraphFormalEvidence>()
                .eq(PaperGraphFormalEvidence::getFormalId, formal.getId())
                .eq(PaperGraphFormalEvidence::getRelationId, relationId)
                .eq(PaperGraphFormalEvidence::getDeleted, 0L)
                .setSql("deleted = id"));
        touchFormal(formal, userId);
        logChange(formal.getProjectId(), formal.getPaperId(), null, formal.getId(), SCOPE_FORMAL,
                "RELATION", relationId, "DELETE",
                "删除正式图谱语义关联：" + truncate(relation.getLabel(), 40), before, null, userId);
    }

    // ------------------------------------------------------------------ 正式图谱编辑：证据

    @Transactional(rollbackFor = Exception.class)
    public EvidenceItem createFormalEvidence(Long projectId, Long paperId, Long userId,
                                             String roleCode, PaperGraphEvidenceRequest request) {
        PaperGraphFormal formal = requireFormal(projectId, paperId, userId, roleCode);
        if (request == null) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "证据请求不能为空");
        }
        checkFormalEvidenceTargets(formal.getId(), request.nodeId(), request.relationId());
        EvidenceFields fields = normalizeNewEvidence(request);
        PaperGraphFormalEvidence entity = insertFormalEvidence(formal, request.nodeId(),
                request.relationId(), fields, userId);
        touchFormal(formal, userId);
        logChange(formal.getProjectId(), formal.getPaperId(), null, formal.getId(), SCOPE_FORMAL,
                "EVIDENCE", entity.getId(), "CREATE", "新增正式图谱证据",
                null, formalEvidenceState(entity), userId);
        return toEvidenceItem(entity);
    }

    @Transactional(rollbackFor = Exception.class)
    public EvidenceItem updateFormalEvidence(Long projectId, Long paperId, Long evidenceId,
                                             Long userId, String roleCode,
                                             PaperGraphEvidenceRequest request) {
        PaperGraphFormal formal = requireFormal(projectId, paperId, userId, roleCode);
        PaperGraphFormalEvidence evidence = requireFormalEvidence(formal.getId(), evidenceId);
        Map<String, Object> before = formalEvidenceState(evidence);
        EvidenceFields fields = mergeEvidenceUpdate(evidence.getEvidenceNature(),
                evidence.getSourceKind(), evidence.getChunkId(), evidence.getPageNumber(),
                evidence.getSection(), evidence.getEvidenceText(), evidence.getReasoning(),
                evidence.getEvidenceLevel(), evidence.getNeedsConfirmation(), request);
        applyEvidenceFieldsToFormal(evidence, fields);
        evidence.setUpdatedBy(userId);
        formalEvidenceMapper.updateById(evidence);
        touchFormal(formal, userId);
        logChange(formal.getProjectId(), formal.getPaperId(), null, formal.getId(), SCOPE_FORMAL,
                "EVIDENCE", evidenceId, "UPDATE", "修改正式图谱证据",
                before, formalEvidenceState(evidence), userId);
        return toEvidenceItem(evidence);
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteFormalEvidence(Long projectId, Long paperId, Long evidenceId,
                                     Long userId, String roleCode) {
        PaperGraphFormal formal = requireFormal(projectId, paperId, userId, roleCode);
        PaperGraphFormalEvidence evidence = requireFormalEvidence(formal.getId(), evidenceId);
        if (evidence.getRelationId() != null) {
            PaperGraphFormalRelation relation = formalRelationMapper.selectById(evidence.getRelationId());
            if (relation != null && KnowledgeRelationTypes.Category.SEMANTIC.name()
                    .equals(relation.getRelationKind())) {
                long remaining = countRelationEvidenceFormal(formal.getId(), evidence.getRelationId(), evidenceId);
                if (remaining == 0) {
                    throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                            "重要语义关联必须保留至少一条证据，不能删除唯一证据");
                }
            }
        }
        Map<String, Object> before = formalEvidenceState(evidence);
        formalEvidenceMapper.update(null, new LambdaUpdateWrapper<PaperGraphFormalEvidence>()
                .eq(PaperGraphFormalEvidence::getId, evidenceId).setSql("deleted = id"));
        touchFormal(formal, userId);
        logChange(formal.getProjectId(), formal.getPaperId(), null, formal.getId(), SCOPE_FORMAL,
                "EVIDENCE", evidenceId, "DELETE", "删除正式图谱证据", before, null, userId);
    }

    // ------------------------------------------------------------------ 节点编辑计划

    private record NodeRef(Long id, Long parentId, String board, String knowledgeType, String title) {
    }

    private record NodePlan(boolean parentChanged, Long parentId, String board, String knowledgeType,
                            String title, String summary, String content, String claimNature,
                            String methodNature, String attributesJson, Integer needsConfirmation,
                            Integer sortOrder) {
    }

    private NodeRef toNodeRef(Long id, Long parentId, String board, String knowledgeType, String title) {
        return new NodeRef(id, parentId, board, knowledgeType, title);
    }

    private NodePlan planNewNode(PaperGraphNodeRequest request, List<NodeRef> refs) {
        if (request == null) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "节点请求不能为空");
        }
        String title = trimToNull(request.title());
        if (title == null) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "节点标题不能为空");
        }
        NodeRef parent = resolveCreateParent(refs, request.parentId(), request.board());
        String board = parent.board();
        String knowledgeType;
        if (request.knowledgeType() == null || request.knowledgeType().isBlank()) {
            knowledgeType = PaperGraphSchema.normalizeKnowledgeType(board, null);
        } else {
            knowledgeType = request.knowledgeType().trim().toUpperCase(Locale.ROOT);
            if (!PaperGraphSchema.isValidKnowledgeType(board, knowledgeType)) {
                throw new BusinessException(ResultCode.PARAM_INVALID,
                        "知识类型「" + request.knowledgeType() + "」不属于板块 " + board);
            }
        }
        String claimNature = request.claimNature() == null
                ? PaperGraphSchema.CLAIM_AUTHOR : requireClaimNature(request.claimNature());
        String methodNature = normalizeOptionalMethodNature(request.methodNature());
        if (!PaperGraphSchema.requiresMethodNature(knowledgeType)) {
            methodNature = null;
        }
        String attributesJson = request.attributes() == null || request.attributes().isEmpty()
                ? null : JsonUtils.toJson(request.attributes());
        int needs = Boolean.TRUE.equals(request.needsConfirmation()) ? 1 : 0;
        int sortOrder = request.sortOrder() != null ? request.sortOrder() : refs.size() + 1;
        return new NodePlan(false, parent.id(), board, knowledgeType, truncate(title, MAX_TITLE),
                truncate(trimToNull(request.summary()), MAX_SUMMARY),
                trimToNull(request.content()), claimNature, methodNature, attributesJson,
                needs, sortOrder);
    }

    private NodeRef resolveCreateParent(List<NodeRef> refs, Long parentId, String board) {
        NodeRef parent;
        if (parentId != null) {
            parent = refs.stream().filter(ref -> Objects.equals(ref.id(), parentId)).findFirst().orElse(null);
            if (parent == null) {
                throw new BusinessException(ResultCode.NOT_FOUND, "上级节点不存在");
            }
            if (board != null && !board.isBlank()) {
                String normalized = PaperGraphSchema.normalizeBoard(board);
                if (!Objects.equals(normalized, parent.board())) {
                    throw new BusinessException(ResultCode.PARAM_INVALID, "节点所属板块与上级节点不一致");
                }
            }
        } else {
            String normalized = PaperGraphSchema.normalizeBoard(board);
            if (normalized == null) {
                throw new BusinessException(ResultCode.PARAM_INVALID, "新增节点必须指定上级节点或所属板块");
            }
            parent = refs.stream()
                    .filter(ref -> PaperGraphSchema.TYPE_BOARD.equals(ref.knowledgeType())
                            && normalized.equals(ref.board()))
                    .findFirst().orElse(null);
            if (parent == null) {
                throw new BusinessException(ResultCode.NOT_FOUND, "目标一级板块节点不存在");
            }
        }
        if (PaperGraphSchema.TYPE_PAPER.equals(parent.knowledgeType())) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "节点不能直接挂在中心论文下，应归属一级板块");
        }
        if (parent.board() == null) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "上级节点缺少板块归属");
        }
        return parent;
    }

    private NodePlan planNodeUpdate(NodeRef current, String summary, String content,
                                    String claimNature, String methodNature, String attributesJson,
                                    Integer needsConfirmation, Integer sortOrder,
                                    PaperGraphNodeRequest request, List<NodeRef> refs) {
        if (request == null) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "节点请求不能为空");
        }
        if (isFixedNode(current.knowledgeType())) {
            if (request.parentId() != null && !Objects.equals(request.parentId(), current.parentId())) {
                throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "中心论文与一级板块节点不可调整上级");
            }
            if (request.board() != null && !Objects.equals(PaperGraphSchema.normalizeBoard(request.board()),
                    current.board())) {
                throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "中心论文与一级板块节点不可修改板块");
            }
            if (request.knowledgeType() != null && !current.knowledgeType()
                    .equals(request.knowledgeType().trim().toUpperCase(Locale.ROOT))) {
                throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "中心论文与一级板块节点不可修改知识类型");
            }
            if (request.title() != null && !safe(current.title()).equals(trimToNull(request.title()))) {
                throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "中心论文与一级板块节点不可修改标题");
            }
            if (request.claimNature() != null || request.methodNature() != null
                    || request.attributes() != null || request.sortOrder() != null) {
                throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                        "中心论文与一级板块节点仅支持修改摘要、内容与待确认标记");
            }
            String newSummary = request.summary() != null
                    ? truncate(trimToNull(request.summary()), MAX_SUMMARY) : summary;
            String newContent = request.content() != null ? trimToNull(request.content()) : content;
            int newNeeds = request.needsConfirmation() != null
                    ? (request.needsConfirmation() ? 1 : 0)
                    : (needsConfirmation == null ? 0 : needsConfirmation);
            return new NodePlan(false, current.parentId(), current.board(), current.knowledgeType(),
                    current.title(), newSummary, newContent, claimNature, methodNature,
                    attributesJson, newNeeds, sortOrder);
        }
        String board = current.board();
        if (request.board() != null && !Objects.equals(PaperGraphSchema.normalizeBoard(request.board()), board)) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                    "节点所属板块不可直接修改，请通过调整上级节点改变层级");
        }
        String newTitle = current.title();
        if (request.title() != null) {
            String title = trimToNull(request.title());
            if (title == null) {
                throw new BusinessException(ResultCode.PARAM_INVALID, "节点标题不能为空");
            }
            newTitle = truncate(title, MAX_TITLE);
        }
        String newSummary = request.summary() != null
                ? truncate(trimToNull(request.summary()), MAX_SUMMARY) : summary;
        String newContent = request.content() != null ? trimToNull(request.content()) : content;
        String newType = current.knowledgeType();
        if (request.knowledgeType() != null) {
            String raw = request.knowledgeType().trim().toUpperCase(Locale.ROOT);
            if (!PaperGraphSchema.isValidKnowledgeType(board, raw)) {
                throw new BusinessException(ResultCode.PARAM_INVALID,
                        "知识类型「" + request.knowledgeType() + "」不属于板块 " + board);
            }
            newType = raw;
        }
        String newClaim = request.claimNature() != null
                ? requireClaimNature(request.claimNature()) : claimNature;
        String newMethod = request.methodNature() != null
                ? normalizeOptionalMethodNature(request.methodNature()) : methodNature;
        if (!PaperGraphSchema.requiresMethodNature(newType)) {
            newMethod = null;
        }
        String newAttributes = request.attributes() != null
                ? (request.attributes().isEmpty() ? null : JsonUtils.toJson(request.attributes()))
                : attributesJson;
        int newNeeds = request.needsConfirmation() != null
                ? (request.needsConfirmation() ? 1 : 0)
                : (needsConfirmation == null ? 0 : needsConfirmation);
        int newSort = request.sortOrder() != null ? request.sortOrder()
                : (sortOrder == null ? 0 : sortOrder);
        Long newParentId = current.parentId();
        boolean parentChanged = false;
        if (request.parentId() != null && !Objects.equals(request.parentId(), current.parentId())) {
            newParentId = validateParentChange(refs, current, request.parentId());
            parentChanged = true;
        }
        return new NodePlan(parentChanged, newParentId, board, newType, newTitle, newSummary,
                newContent, newClaim, newMethod, newAttributes, newNeeds, newSort);
    }

    private Long validateParentChange(List<NodeRef> refs, NodeRef current, Long requestedParentId) {
        if (Objects.equals(requestedParentId, current.id())) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "节点不能成为自己的上级");
        }
        Map<Long, NodeRef> byId = new HashMap<>();
        for (NodeRef ref : refs) {
            byId.put(ref.id(), ref);
        }
        NodeRef parent = byId.get(requestedParentId);
        if (parent == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "上级节点不存在");
        }
        if (PaperGraphSchema.TYPE_PAPER.equals(parent.knowledgeType())) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "节点不能直接挂在中心论文下，应归属一级板块");
        }
        if (!Objects.equals(parent.board(), current.board())) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "层级调整不能跨板块");
        }
        Set<Long> visited = new HashSet<>();
        NodeRef cursor = parent;
        while (cursor != null) {
            if (Objects.equals(cursor.id(), current.id())) {
                throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "层级归属不能形成循环");
            }
            if (!visited.add(cursor.id())) {
                throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "层级归属不能形成循环");
            }
            cursor = cursor.parentId() == null ? null : byId.get(cursor.parentId());
        }
        return requestedParentId;
    }

    private void applyPlanToDraftNode(PaperGraphNode entity, NodePlan plan) {
        entity.setParentId(plan.parentId());
        entity.setBoard(plan.board());
        entity.setKnowledgeType(plan.knowledgeType());
        entity.setTitle(plan.title());
        entity.setSummary(plan.summary());
        entity.setContent(plan.content());
        entity.setClaimNature(plan.claimNature());
        entity.setMethodNature(plan.methodNature());
        entity.setAttributesJson(plan.attributesJson());
        entity.setNeedsConfirmation(plan.needsConfirmation() == null ? 0 : plan.needsConfirmation());
        entity.setSortOrder(plan.sortOrder() == null ? 0 : plan.sortOrder());
    }

    private void applyPlanToFormalNode(PaperGraphFormalNode entity, NodePlan plan) {
        entity.setParentId(plan.parentId());
        entity.setBoard(plan.board());
        entity.setKnowledgeType(plan.knowledgeType());
        entity.setTitle(plan.title());
        entity.setSummary(plan.summary());
        entity.setContent(plan.content());
        entity.setClaimNature(plan.claimNature());
        entity.setMethodNature(plan.methodNature());
        entity.setAttributesJson(plan.attributesJson());
        entity.setNeedsConfirmation(0);
        entity.setSortOrder(plan.sortOrder() == null ? 0 : plan.sortOrder());
    }

    // ------------------------------------------------------------------ 关系编辑计划

    private record EvidenceFields(String evidenceNature, String sourceKind, Long chunkId,
                                  Integer pageNumber, String section, String evidenceText,
                                  String reasoning, String evidenceLevel, int needsConfirmation) {
    }

    private record RelationPlan(Long sourceNodeId, Long targetNodeId, String relationType,
                                String description, String evidenceNature, BigDecimal confidence,
                                int needsConfirmation, List<EvidenceFields> evidence) {
    }

    private RelationPlan planNewRelation(PaperGraphRelationRequest request, List<NodeRef> refs) {
        if (request == null) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "关系请求不能为空");
        }
        if (request.relationType() != null
                && KnowledgeRelationTypes.HIERARCHY_CODE.equalsIgnoreCase(request.relationType().trim())) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                    "层级归属关系由节点父子结构自动维护，不能手工创建");
        }
        String type = requireSemanticType(request.relationType());
        validateRelationEndpoints(refs, request.sourceNodeId(), request.targetNodeId());
        String description = trimToNull(request.description());
        if (description == null) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "重要语义关联必须填写关系说明");
        }
        String evidenceNature = request.evidenceNature() == null
                ? PaperGraphSchema.EVIDENCE_DIRECT : requireEvidenceNature(request.evidenceNature());
        if (request.evidence() == null || request.evidence().isEmpty()) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                    "没有证据的关系不创建：请至少提供一条原文证据");
        }
        List<EvidenceFields> evidence = new ArrayList<>();
        for (PaperGraphEvidenceRequest item : request.evidence()) {
            evidence.add(normalizeNewEvidence(item));
        }
        if (PaperGraphSchema.EVIDENCE_INFERRED.equals(evidenceNature)
                && evidence.stream().allMatch(item -> safe(item.reasoning()).isBlank())) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                    "推理证据关系必须提供推理依据");
        }
        return new RelationPlan(request.sourceNodeId(), request.targetNodeId(), type,
                truncate(description, MAX_DESCRIPTION), evidenceNature,
                validateConfidence(request.confidence()),
                Boolean.TRUE.equals(request.needsConfirmation()) ? 1 : 0, evidence);
    }

    private RelationPlan planRelationUpdate(PaperGraphRelationRequest request, Long currentSource,
                                            Long currentTarget, String currentType,
                                            String currentDescription, String currentEvidenceNature,
                                            BigDecimal currentConfidence, Integer currentNeeds,
                                            List<NodeRef> refs) {
        if (request == null) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "关系请求不能为空");
        }
        Long sourceId = request.sourceNodeId() == null ? currentSource : request.sourceNodeId();
        Long targetId = request.targetNodeId() == null ? currentTarget : request.targetNodeId();
        validateRelationEndpoints(refs, sourceId, targetId);
        String type = request.relationType() == null ? currentType
                : requireSemanticType(request.relationType());
        if (!KnowledgeRelationTypes.isControlledSemantic(type)) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                    "关系类型必须为受控六类重要语义关联之一");
        }
        String description = currentDescription;
        if (request.description() != null) {
            description = trimToNull(request.description());
            if (description == null) {
                throw new BusinessException(ResultCode.PARAM_INVALID, "重要语义关联必须填写关系说明");
            }
        }
        String evidenceNature = request.evidenceNature() == null ? currentEvidenceNature
                : requireEvidenceNature(request.evidenceNature());
        BigDecimal confidence = request.confidence() == null ? currentConfidence
                : validateConfidence(request.confidence());
        int needs = request.needsConfirmation() == null
                ? (currentNeeds == null ? 0 : currentNeeds)
                : (request.needsConfirmation() ? 1 : 0);
        return new RelationPlan(sourceId, targetId, type, truncate(description, MAX_DESCRIPTION),
                evidenceNature, confidence, needs, List.of());
    }

    private void applyNewRelationPlan(PaperGraphRelation entity, RelationPlan plan) {
        entity.setSourceNodeId(plan.sourceNodeId());
        entity.setTargetNodeId(plan.targetNodeId());
        entity.setRelationKind(KnowledgeRelationTypes.Category.SEMANTIC.name());
        entity.setRelationType(plan.relationType());
        entity.setLabel(KnowledgeRelationTypes.labelOf(plan.relationType(),
                KnowledgeRelationTypes.MODEL_CONTROLLED));
        entity.setDescription(plan.description());
        entity.setEvidenceNature(plan.evidenceNature());
        entity.setConfidence(plan.confidence());
        entity.setNeedsConfirmation(plan.needsConfirmation());
    }

    private void applyNewFormalRelationPlan(PaperGraphFormalRelation entity, RelationPlan plan) {
        entity.setSourceNodeId(plan.sourceNodeId());
        entity.setTargetNodeId(plan.targetNodeId());
        entity.setRelationKind(KnowledgeRelationTypes.Category.SEMANTIC.name());
        entity.setRelationType(plan.relationType());
        entity.setLabel(KnowledgeRelationTypes.labelOf(plan.relationType(),
                KnowledgeRelationTypes.MODEL_CONTROLLED));
        entity.setDescription(plan.description());
        entity.setEvidenceNature(plan.evidenceNature());
        entity.setConfidence(plan.confidence());
        entity.setNeedsConfirmation(0);
    }

    private void validateRelationEndpoints(List<NodeRef> refs, Long sourceId, Long targetId) {
        if (sourceId == null || targetId == null) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "语义关联必须指定起点和终点节点");
        }
        if (sourceId.equals(targetId)) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "语义关联不能连接同一节点");
        }
        boolean sourceExists = refs.stream().anyMatch(ref -> Objects.equals(ref.id(), sourceId));
        boolean targetExists = refs.stream().anyMatch(ref -> Objects.equals(ref.id(), targetId));
        if (!sourceExists || !targetExists) {
            throw new BusinessException(ResultCode.NOT_FOUND, "语义关联端点节点不存在");
        }
    }

    private String requireSemanticType(String raw) {
        String type = KnowledgeRelationTypes.normalizeSemantic(raw);
        if (type == null) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                    "关系类型不在受控六类范围内（支撑/使用/验证/支持/改进/比较）");
        }
        return type;
    }

    private String requireEvidenceNature(String raw) {
        String nature = PaperGraphSchema.normalizeEvidenceNature(raw);
        if (nature == null) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "证据性质必须为直接证据或推理证据");
        }
        return nature;
    }

    private String requireClaimNature(String raw) {
        String claim = PaperGraphSchema.normalizeClaimNature(raw, null);
        if (claim == null) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "陈述性质必须为作者明确陈述或 AI 分析");
        }
        return claim;
    }

    private String normalizeOptionalMethodNature(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String nature = PaperGraphSchema.normalizeMethodNature(raw);
        if (nature == null) {
            throw new BusinessException(ResultCode.PARAM_INVALID,
                    "方法性质必须为 ORIGINAL / IMPROVED / ADOPTED / REFERENCED");
        }
        return nature;
    }

    private BigDecimal validateConfidence(BigDecimal confidence) {
        if (confidence == null) {
            return null;
        }
        if (confidence.compareTo(BigDecimal.ZERO) < 0 || confidence.compareTo(BigDecimal.ONE) > 0) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "置信度必须在 0 到 1 之间");
        }
        return confidence;
    }

    private void ensureNoDuplicateDraftRelation(Long draftId, Long excludeId, Long sourceId,
                                                Long targetId, String type) {
        List<PaperGraphRelation> relations = draftRelations(draftId);
        for (PaperGraphRelation relation : relations) {
            if (!KnowledgeRelationTypes.Category.SEMANTIC.name().equals(relation.getRelationKind())) {
                continue;
            }
            if (excludeId != null && Objects.equals(relation.getId(), excludeId)) {
                continue;
            }
            if (sameRelation(relation.getRelationType(), relation.getSourceNodeId(),
                    relation.getTargetNodeId(), type, sourceId, targetId)) {
                throw new BusinessException(ResultCode.STATE_CONFLICT, "相同端点与类型的语义关联已存在");
            }
        }
    }

    private void ensureNoDuplicateFormalRelation(Long formalId, Long excludeId, Long sourceId,
                                                 Long targetId, String type) {
        List<PaperGraphFormalRelation> relations = formalRelations(formalId);
        for (PaperGraphFormalRelation relation : relations) {
            if (!KnowledgeRelationTypes.Category.SEMANTIC.name().equals(relation.getRelationKind())) {
                continue;
            }
            if (excludeId != null && Objects.equals(relation.getId(), excludeId)) {
                continue;
            }
            if (sameRelation(relation.getRelationType(), relation.getSourceNodeId(),
                    relation.getTargetNodeId(), type, sourceId, targetId)) {
                throw new BusinessException(ResultCode.STATE_CONFLICT, "相同端点与类型的语义关联已存在");
            }
        }
    }

    private boolean sameRelation(String leftType, Long leftSource, Long leftTarget,
                                 String rightType, Long rightSource, Long rightTarget) {
        if (!Objects.equals(leftType, rightType)) {
            return false;
        }
        if (Objects.equals(leftSource, rightSource) && Objects.equals(leftTarget, rightTarget)) {
            return true;
        }
        return KnowledgeRelationTypes.COMPARES.equals(rightType)
                && Objects.equals(leftSource, rightTarget) && Objects.equals(leftTarget, rightSource);
    }

    // ------------------------------------------------------------------ 证据字段规范化

    private EvidenceFields normalizeNewEvidence(PaperGraphEvidenceRequest request) {
        if (request == null) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "证据请求不能为空");
        }
        String nature = request.evidenceNature() == null || request.evidenceNature().isBlank()
                ? PaperGraphSchema.EVIDENCE_DIRECT : requireEvidenceNature(request.evidenceNature());
        String sourceKind = normalizeSourceKindStrict(request.sourceKind());
        Integer pageNumber = validatePageNumber(request.pageNumber());
        String section = truncate(trimToNull(request.section()), MAX_SECTION);
        String evidenceText = truncate(trimToNull(request.evidenceText()), MAX_EVIDENCE_TEXT);
        String reasoning = truncate(trimToNull(request.reasoning()), MAX_EVIDENCE_TEXT);
        String evidenceLevel = normalizeEvidenceLevelStrict(request.evidenceLevel());
        int needs = Boolean.TRUE.equals(request.needsConfirmation()) ? 1 : 0;
        validateEvidenceContent(nature, pageNumber, section, evidenceText, reasoning, evidenceLevel);
        return new EvidenceFields(nature, sourceKind, request.chunkId(), pageNumber, section,
                evidenceText, reasoning, evidenceLevel, needs);
    }

    private EvidenceFields mergeEvidenceUpdate(String currentNature, String currentSourceKind,
                                               Long currentChunkId, Integer currentPageNumber,
                                               String currentSection, String currentEvidenceText,
                                               String currentReasoning, String currentEvidenceLevel,
                                               Integer currentNeeds,
                                               PaperGraphEvidenceRequest request) {
        if (request == null) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "证据请求不能为空");
        }
        String nature = request.evidenceNature() == null ? currentNature
                : requireEvidenceNature(request.evidenceNature());
        String sourceKind = request.sourceKind() == null ? currentSourceKind
                : normalizeSourceKindStrict(request.sourceKind());
        Long chunkId = request.chunkId() != null ? request.chunkId() : currentChunkId;
        Integer pageNumber = request.pageNumber() != null
                ? validatePageNumber(request.pageNumber()) : currentPageNumber;
        String section = request.section() != null
                ? truncate(trimToNull(request.section()), MAX_SECTION) : currentSection;
        String evidenceText = request.evidenceText() != null
                ? truncate(trimToNull(request.evidenceText()), MAX_EVIDENCE_TEXT) : currentEvidenceText;
        String reasoning = request.reasoning() != null
                ? truncate(trimToNull(request.reasoning()), MAX_EVIDENCE_TEXT) : currentReasoning;
        String evidenceLevel = request.evidenceLevel() != null
                ? normalizeEvidenceLevelStrict(request.evidenceLevel()) : currentEvidenceLevel;
        int needs = request.needsConfirmation() == null
                ? (currentNeeds == null ? 0 : currentNeeds)
                : (request.needsConfirmation() ? 1 : 0);
        validateEvidenceContent(nature, pageNumber, section, evidenceText, reasoning, evidenceLevel);
        return new EvidenceFields(nature, sourceKind, chunkId, pageNumber, section, evidenceText,
                reasoning, evidenceLevel, needs);
    }

    private void validateEvidenceContent(String nature, Integer pageNumber, String section,
                                         String evidenceText, String reasoning, String evidenceLevel) {
        if (PaperGraphSchema.EVIDENCE_INFERRED.equals(nature) && safe(reasoning).isBlank()) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "推理证据必须填写推理依据");
        }
        if (PaperGraphSchema.EVIDENCE_DIRECT.equals(nature)
                && safe(evidenceText).isBlank() && safe(section).isBlank() && pageNumber == null) {
            throw new BusinessException(ResultCode.PARAM_INVALID,
                    "直接证据必须提供原文片段、章节或页码");
        }
    }

    private String normalizeSourceKindStrict(String raw) {
        if (raw == null || raw.isBlank()) {
            return PaperGraphSchema.SOURCE_PARAGRAPH;
        }
        if (!PaperGraphSchema.isSourceKind(raw)) {
            throw new BusinessException(ResultCode.PARAM_INVALID,
                    "证据来源类型必须为 PARAGRAPH / FIGURE / TABLE / FORMULA");
        }
        return PaperGraphSchema.normalizeSourceKind(raw);
    }

    private String normalizeEvidenceLevelStrict(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String level = PaperGraphSchema.normalizeEvidenceLevel(raw);
        if (level == null) {
            throw new BusinessException(ResultCode.PARAM_INVALID,
                    "证据程度必须为有证据支持（SUPPORTED）或待进一步验证（TO_VERIFY）");
        }
        return level;
    }

    private Integer validatePageNumber(Integer pageNumber) {
        if (pageNumber == null) {
            return null;
        }
        if (pageNumber < 1) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "证据页码必须为正整数");
        }
        return pageNumber;
    }

    // ------------------------------------------------------------------ 层级关系同步

    private void syncDraftHierarchy(PaperGraphDraft draft, Long nodeId, Long newParentId, Long userId) {
        relationMapper.update(null, new LambdaUpdateWrapper<PaperGraphRelation>()
                .eq(PaperGraphRelation::getDraftId, draft.getId())
                .eq(PaperGraphRelation::getTargetNodeId, nodeId)
                .eq(PaperGraphRelation::getRelationKind, KnowledgeRelationTypes.Category.HIERARCHY.name())
                .eq(PaperGraphRelation::getDeleted, 0L)
                .setSql("deleted = id"));
        insertDraftHierarchyRelation(draft, newParentId, nodeId, userId);
    }

    private void syncFormalHierarchy(PaperGraphFormal formal, Long nodeId, Long newParentId, Long userId) {
        formalRelationMapper.update(null, new LambdaUpdateWrapper<PaperGraphFormalRelation>()
                .eq(PaperGraphFormalRelation::getFormalId, formal.getId())
                .eq(PaperGraphFormalRelation::getTargetNodeId, nodeId)
                .eq(PaperGraphFormalRelation::getRelationKind, KnowledgeRelationTypes.Category.HIERARCHY.name())
                .eq(PaperGraphFormalRelation::getDeleted, 0L)
                .setSql("deleted = id"));
        insertFormalHierarchyRelation(formal, newParentId, nodeId, userId);
    }

    private void insertDraftHierarchyRelation(PaperGraphDraft draft, Long sourceId, Long targetId, Long userId) {
        PaperGraphRelation relation = new PaperGraphRelation();
        relation.setDraftId(draft.getId());
        relation.setProjectId(draft.getProjectId());
        relation.setPaperId(draft.getPaperId());
        relation.setSourceNodeId(sourceId);
        relation.setTargetNodeId(targetId);
        relation.setRelationKind(KnowledgeRelationTypes.Category.HIERARCHY.name());
        relation.setRelationType(KnowledgeRelationTypes.HIERARCHY_CODE);
        relation.setLabel(KnowledgeRelationTypes.HIERARCHY.label());
        relation.setDescription("");
        relation.setNeedsConfirmation(0);
        relation.setCreatedBy(userId);
        relation.setUpdatedBy(userId);
        relationMapper.insert(relation);
    }

    private void insertFormalHierarchyRelation(PaperGraphFormal formal, Long sourceId, Long targetId, Long userId) {
        PaperGraphFormalRelation relation = new PaperGraphFormalRelation();
        relation.setFormalId(formal.getId());
        relation.setProjectId(formal.getProjectId());
        relation.setPaperId(formal.getPaperId());
        relation.setSourceNodeId(sourceId);
        relation.setTargetNodeId(targetId);
        relation.setRelationKind(KnowledgeRelationTypes.Category.HIERARCHY.name());
        relation.setRelationType(KnowledgeRelationTypes.HIERARCHY_CODE);
        relation.setLabel(KnowledgeRelationTypes.HIERARCHY.label());
        relation.setDescription("");
        relation.setNeedsConfirmation(0);
        relation.setCreatedBy(userId);
        relation.setUpdatedBy(userId);
        formalRelationMapper.insert(relation);
    }

    // ------------------------------------------------------------------ 级联删除

    private List<Long> cascadeDeleteDraftNode(PaperGraphDraft draft, PaperGraphNode root, Long userId) {
        List<PaperGraphNode> allNodes = draftNodes(draft.getId());
        Set<Long> nodeIds = collectDescendantIdsFromDraft(allNodes, root.getId());
        List<PaperGraphRelation> relations = draftRelations(draft.getId());
        Set<Long> relationIds = new LinkedHashSet<>();
        for (PaperGraphRelation relation : relations) {
            if (nodeIds.contains(relation.getSourceNodeId()) || nodeIds.contains(relation.getTargetNodeId())) {
                relationIds.add(relation.getId());
            }
        }
        nodeMapper.update(null, new LambdaUpdateWrapper<PaperGraphNode>()
                .in(PaperGraphNode::getId, nodeIds).setSql("deleted = id"));
        if (!relationIds.isEmpty()) {
            relationMapper.update(null, new LambdaUpdateWrapper<PaperGraphRelation>()
                    .in(PaperGraphRelation::getId, relationIds).setSql("deleted = id"));
            evidenceMapper.update(null, new LambdaUpdateWrapper<PaperGraphEvidence>()
                    .eq(PaperGraphEvidence::getDraftId, draft.getId())
                    .in(PaperGraphEvidence::getRelationId, relationIds)
                    .eq(PaperGraphEvidence::getDeleted, 0L).setSql("deleted = id"));
        }
        evidenceMapper.update(null, new LambdaUpdateWrapper<PaperGraphEvidence>()
                .eq(PaperGraphEvidence::getDraftId, draft.getId())
                .in(PaperGraphEvidence::getNodeId, nodeIds)
                .eq(PaperGraphEvidence::getDeleted, 0L).setSql("deleted = id"));
        return new ArrayList<>(nodeIds);
    }

    private List<Long> cascadeDeleteFormalNode(PaperGraphFormal formal, PaperGraphFormalNode root, Long userId) {
        List<PaperGraphFormalNode> allNodes = formalNodes(formal.getId());
        Set<Long> nodeIds = collectDescendantIdsFromFormal(allNodes, root.getId());
        List<PaperGraphFormalRelation> relations = formalRelations(formal.getId());
        Set<Long> relationIds = new LinkedHashSet<>();
        for (PaperGraphFormalRelation relation : relations) {
            if (nodeIds.contains(relation.getSourceNodeId()) || nodeIds.contains(relation.getTargetNodeId())) {
                relationIds.add(relation.getId());
            }
        }
        formalNodeMapper.update(null, new LambdaUpdateWrapper<PaperGraphFormalNode>()
                .in(PaperGraphFormalNode::getId, nodeIds).setSql("deleted = id"));
        if (!relationIds.isEmpty()) {
            formalRelationMapper.update(null, new LambdaUpdateWrapper<PaperGraphFormalRelation>()
                    .in(PaperGraphFormalRelation::getId, relationIds).setSql("deleted = id"));
            formalEvidenceMapper.update(null, new LambdaUpdateWrapper<PaperGraphFormalEvidence>()
                    .eq(PaperGraphFormalEvidence::getFormalId, formal.getId())
                    .in(PaperGraphFormalEvidence::getRelationId, relationIds)
                    .eq(PaperGraphFormalEvidence::getDeleted, 0L).setSql("deleted = id"));
        }
        formalEvidenceMapper.update(null, new LambdaUpdateWrapper<PaperGraphFormalEvidence>()
                .eq(PaperGraphFormalEvidence::getFormalId, formal.getId())
                .in(PaperGraphFormalEvidence::getNodeId, nodeIds)
                .eq(PaperGraphFormalEvidence::getDeleted, 0L).setSql("deleted = id"));
        return new ArrayList<>(nodeIds);
    }

    private Set<Long> collectDescendantIdsFromDraft(List<PaperGraphNode> nodes, Long rootId) {
        Set<Long> result = new LinkedHashSet<>();
        result.add(rootId);
        boolean added = true;
        while (added) {
            added = false;
            for (PaperGraphNode node : nodes) {
                if (node.getId() != null && !result.contains(node.getId())
                        && node.getParentId() != null && result.contains(node.getParentId())) {
                    result.add(node.getId());
                    added = true;
                }
            }
        }
        return result;
    }

    private Set<Long> collectDescendantIdsFromFormal(List<PaperGraphFormalNode> nodes, Long rootId) {
        Set<Long> result = new LinkedHashSet<>();
        result.add(rootId);
        boolean added = true;
        while (added) {
            added = false;
            for (PaperGraphFormalNode node : nodes) {
                if (node.getId() != null && !result.contains(node.getId())
                        && node.getParentId() != null && result.contains(node.getParentId())) {
                    result.add(node.getId());
                    added = true;
                }
            }
        }
        return result;
    }

    // ------------------------------------------------------------------ 数据访问辅助

    private void requirePaperInProject(Long projectId, Long paperId, Long userId, String roleCode) {
        accessGuard.require(projectId, userId, roleCode);
        paperService.requireAccessible(paperId, userId, roleCode);
    }

    private PaperGraphDraft requireDraft(Long projectId, Long draftId, Long userId, String roleCode) {
        accessGuard.require(projectId, userId, roleCode);
        PaperGraphDraft draft = draftMapper.selectById(draftId);
        if (draft == null || isDeleted(draft.getDeleted()) || !Objects.equals(projectId, draft.getProjectId())) {
            throw new BusinessException(ResultCode.NOT_FOUND, "图谱草稿不存在");
        }
        paperService.requireAccessible(draft.getPaperId(), userId, roleCode);
        return draft;
    }

    private PaperGraphDraft requireEditableDraft(Long projectId, Long draftId, Long userId, String roleCode) {
        PaperGraphDraft draft = requireDraft(projectId, draftId, userId, roleCode);
        if (!DRAFT_READY.equals(draft.getStatus())) {
            if (DRAFT_APPROVED.equals(draft.getStatus())) {
                throw new BusinessException(ResultCode.STATE_CONFLICT, "该草稿已审核通过，不能继续编辑草稿");
            }
            throw new BusinessException(ResultCode.STATE_CONFLICT, "仅待审核的草稿可以编辑");
        }
        return draft;
    }

    private PaperGraphFormal findFormal(Long projectId, Long paperId) {
        List<PaperGraphFormal> rows = formalMapper.selectList(new LambdaQueryWrapper<PaperGraphFormal>()
                .eq(PaperGraphFormal::getProjectId, projectId)
                .eq(PaperGraphFormal::getPaperId, paperId)
                .eq(PaperGraphFormal::getDeleted, 0L)
                .orderByDesc(PaperGraphFormal::getId)
                .last("LIMIT 1"));
        return rows.isEmpty() ? null : rows.get(0);
    }

    private PaperGraphFormal requireFormal(Long projectId, Long paperId, Long userId, String roleCode) {
        requirePaperInProject(projectId, paperId, userId, roleCode);
        PaperGraphFormal formal = findFormal(projectId, paperId);
        if (formal == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "正式图谱尚未生成，请先完成整图审核");
        }
        return formal;
    }

    private List<PaperGraphNode> draftNodes(Long draftId) {
        return nodeMapper.selectList(new LambdaQueryWrapper<PaperGraphNode>()
                .eq(PaperGraphNode::getDraftId, draftId)
                .eq(PaperGraphNode::getDeleted, 0L)
                .orderByAsc(PaperGraphNode::getSortOrder)
                .orderByAsc(PaperGraphNode::getId));
    }

    private List<PaperGraphRelation> draftRelations(Long draftId) {
        return relationMapper.selectList(new LambdaQueryWrapper<PaperGraphRelation>()
                .eq(PaperGraphRelation::getDraftId, draftId)
                .eq(PaperGraphRelation::getDeleted, 0L)
                .orderByAsc(PaperGraphRelation::getId));
    }

    private List<PaperGraphEvidence> draftEvidence(Long draftId) {
        return evidenceMapper.selectList(new LambdaQueryWrapper<PaperGraphEvidence>()
                .eq(PaperGraphEvidence::getDraftId, draftId)
                .eq(PaperGraphEvidence::getDeleted, 0L)
                .orderByAsc(PaperGraphEvidence::getId));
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

    private List<NodeRef> draftNodeRefs(Long draftId) {
        return draftNodes(draftId).stream()
                .map(node -> toNodeRef(node.getId(), node.getParentId(), node.getBoard(),
                        node.getKnowledgeType(), node.getTitle()))
                .toList();
    }

    private List<NodeRef> formalNodeRefs(Long formalId) {
        return formalNodes(formalId).stream()
                .map(node -> toNodeRef(node.getId(), node.getParentId(), node.getBoard(),
                        node.getKnowledgeType(), node.getTitle()))
                .toList();
    }

    private PaperGraphNode requireDraftNode(Long draftId, Long nodeId) {
        PaperGraphNode node = nodeMapper.selectById(nodeId);
        if (node == null || isDeleted(node.getDeleted()) || !Objects.equals(node.getDraftId(), draftId)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "草稿节点不存在");
        }
        return node;
    }

    private PaperGraphRelation requireDraftRelation(Long draftId, Long relationId) {
        PaperGraphRelation relation = relationMapper.selectById(relationId);
        if (relation == null || isDeleted(relation.getDeleted())
                || !Objects.equals(relation.getDraftId(), draftId)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "草稿关系不存在");
        }
        return relation;
    }

    private PaperGraphEvidence requireDraftEvidence(Long draftId, Long evidenceId) {
        PaperGraphEvidence evidence = evidenceMapper.selectById(evidenceId);
        if (evidence == null || isDeleted(evidence.getDeleted())
                || !Objects.equals(evidence.getDraftId(), draftId)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "草稿证据不存在");
        }
        return evidence;
    }

    private PaperGraphFormalNode requireFormalNode(Long formalId, Long nodeId) {
        PaperGraphFormalNode node = formalNodeMapper.selectById(nodeId);
        if (node == null || isDeleted(node.getDeleted()) || !Objects.equals(node.getFormalId(), formalId)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "正式图谱节点不存在");
        }
        return node;
    }

    private PaperGraphFormalRelation requireFormalRelation(Long formalId, Long relationId) {
        PaperGraphFormalRelation relation = formalRelationMapper.selectById(relationId);
        if (relation == null || isDeleted(relation.getDeleted())
                || !Objects.equals(relation.getFormalId(), formalId)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "正式图谱关系不存在");
        }
        return relation;
    }

    private PaperGraphFormalEvidence requireFormalEvidence(Long formalId, Long evidenceId) {
        PaperGraphFormalEvidence evidence = formalEvidenceMapper.selectById(evidenceId);
        if (evidence == null || isDeleted(evidence.getDeleted())
                || !Objects.equals(evidence.getFormalId(), formalId)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "正式图谱证据不存在");
        }
        return evidence;
    }

    private void touchDraft(PaperGraphDraft draft, Long userId) {
        draftMapper.update(null, new LambdaUpdateWrapper<PaperGraphDraft>()
                .eq(PaperGraphDraft::getId, draft.getId())
                .set(PaperGraphDraft::getEditedByUser, 1)
                .set(PaperGraphDraft::getUpdatedBy, userId));
        draft.setEditedByUser(1);
    }

    private void touchFormal(PaperGraphFormal formal, Long userId) {
        formalMapper.update(null, new LambdaUpdateWrapper<PaperGraphFormal>()
                .eq(PaperGraphFormal::getId, formal.getId())
                .set(PaperGraphFormal::getUpdatedBy, userId));
    }

    private long countDraftNodes(Long draftId) {
        Long count = nodeMapper.selectCount(new LambdaQueryWrapper<PaperGraphNode>()
                .eq(PaperGraphNode::getDraftId, draftId).eq(PaperGraphNode::getDeleted, 0L));
        return count == null ? 0 : count;
    }

    private long countDraftRelations(Long draftId) {
        Long count = relationMapper.selectCount(new LambdaQueryWrapper<PaperGraphRelation>()
                .eq(PaperGraphRelation::getDraftId, draftId).eq(PaperGraphRelation::getDeleted, 0L));
        return count == null ? 0 : count;
    }

    private long countDraftEvidence(Long draftId) {
        Long count = evidenceMapper.selectCount(new LambdaQueryWrapper<PaperGraphEvidence>()
                .eq(PaperGraphEvidence::getDraftId, draftId).eq(PaperGraphEvidence::getDeleted, 0L));
        return count == null ? 0 : count;
    }

    private long countRelationEvidenceDraft(Long draftId, Long relationId, Long excludeId) {
        List<PaperGraphEvidence> rows = evidenceMapper.selectList(new LambdaQueryWrapper<PaperGraphEvidence>()
                .eq(PaperGraphEvidence::getDraftId, draftId)
                .eq(PaperGraphEvidence::getRelationId, relationId)
                .eq(PaperGraphEvidence::getDeleted, 0L)
                .ne(excludeId != null, PaperGraphEvidence::getId, excludeId));
        return rows.size();
    }

    private long countRelationEvidenceFormal(Long formalId, Long relationId, Long excludeId) {
        List<PaperGraphFormalEvidence> rows = formalEvidenceMapper.selectList(
                new LambdaQueryWrapper<PaperGraphFormalEvidence>()
                        .eq(PaperGraphFormalEvidence::getFormalId, formalId)
                        .eq(PaperGraphFormalEvidence::getRelationId, relationId)
                        .eq(PaperGraphFormalEvidence::getDeleted, 0L)
                        .ne(excludeId != null, PaperGraphFormalEvidence::getId, excludeId));
        return rows.size();
    }

    private void checkEvidenceTargets(Long draftId, Long nodeId, Long relationId) {
        if ((nodeId == null) == (relationId == null)) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "证据必须且只能绑定一个节点或关系");
        }
        if (nodeId != null) {
            requireDraftNode(draftId, nodeId);
        } else {
            requireDraftRelation(draftId, relationId);
        }
    }

    private void checkFormalEvidenceTargets(Long formalId, Long nodeId, Long relationId) {
        if ((nodeId == null) == (relationId == null)) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "证据必须且只能绑定一个节点或关系");
        }
        if (nodeId != null) {
            requireFormalNode(formalId, nodeId);
        } else {
            requireFormalRelation(formalId, relationId);
        }
    }

    private PaperGraphEvidence insertDraftEvidence(PaperGraphDraft draft, Long nodeId, Long relationId,
                                                   EvidenceFields fields, Long userId) {
        PaperGraphEvidence entity = new PaperGraphEvidence();
        entity.setDraftId(draft.getId());
        entity.setProjectId(draft.getProjectId());
        entity.setPaperId(draft.getPaperId());
        entity.setNodeId(nodeId);
        entity.setRelationId(relationId);
        entity.setEvidenceNature(fields.evidenceNature());
        entity.setSourceKind(fields.sourceKind());
        entity.setChunkId(fields.chunkId());
        entity.setPageNumber(fields.pageNumber());
        entity.setSection(fields.section());
        entity.setEvidenceText(fields.evidenceText());
        entity.setReasoning(fields.reasoning());
        entity.setEvidenceLevel(fields.evidenceLevel());
        entity.setNeedsConfirmation(fields.needsConfirmation());
        entity.setUpdatedBy(userId);
        evidenceMapper.insert(entity);
        return entity;
    }

    private PaperGraphFormalEvidence insertFormalEvidence(PaperGraphFormal formal, Long nodeId,
                                                          Long relationId, EvidenceFields fields,
                                                          Long userId) {
        PaperGraphFormalEvidence entity = new PaperGraphFormalEvidence();
        entity.setFormalId(formal.getId());
        entity.setProjectId(formal.getProjectId());
        entity.setPaperId(formal.getPaperId());
        entity.setNodeId(nodeId);
        entity.setRelationId(relationId);
        entity.setEvidenceNature(fields.evidenceNature());
        entity.setSourceKind(fields.sourceKind());
        entity.setChunkId(fields.chunkId());
        entity.setPageNumber(fields.pageNumber());
        entity.setSection(fields.section());
        entity.setEvidenceText(fields.evidenceText());
        entity.setReasoning(fields.reasoning());
        entity.setEvidenceLevel(fields.evidenceLevel());
        entity.setNeedsConfirmation(0);
        entity.setUpdatedBy(userId);
        formalEvidenceMapper.insert(entity);
        return entity;
    }

    private void applyEvidenceFieldsToDraft(PaperGraphEvidence entity, EvidenceFields fields) {
        entity.setEvidenceNature(fields.evidenceNature());
        entity.setSourceKind(fields.sourceKind());
        entity.setChunkId(fields.chunkId());
        entity.setPageNumber(fields.pageNumber());
        entity.setSection(fields.section());
        entity.setEvidenceText(fields.evidenceText());
        entity.setReasoning(fields.reasoning());
        entity.setEvidenceLevel(fields.evidenceLevel());
        entity.setNeedsConfirmation(fields.needsConfirmation());
    }

    private void applyEvidenceFieldsToFormal(PaperGraphFormalEvidence entity, EvidenceFields fields) {
        entity.setEvidenceNature(fields.evidenceNature());
        entity.setSourceKind(fields.sourceKind());
        entity.setChunkId(fields.chunkId());
        entity.setPageNumber(fields.pageNumber());
        entity.setSection(fields.section());
        entity.setEvidenceText(fields.evidenceText());
        entity.setReasoning(fields.reasoning());
        entity.setEvidenceLevel(fields.evidenceLevel());
        entity.setNeedsConfirmation(0);
    }

    // ------------------------------------------------------------------ 响应组装

    private Snapshot draftSnapshot(Long draftId) {
        return PaperGraphDiff.ofDraft(draftNodes(draftId), draftRelations(draftId), draftEvidence(draftId));
    }

    private Snapshot formalSnapshot(Long formalId) {
        return PaperGraphDiff.ofFormal(formalNodes(formalId), formalRelations(formalId),
                formalEvidence(formalId));
    }

    private PaperGraphDetailResponse draftDetail(PaperGraphDraft draft) {
        List<PaperGraphNode> nodes = draftNodes(draft.getId());
        List<PaperGraphRelation> relations = draftRelations(draft.getId());
        List<PaperGraphEvidence> evidences = draftEvidence(draft.getId());
        List<NodeItem> nodeItems = nodes.stream().map(node -> toNodeItem(node, null)).toList();
        List<RelationItem> relationItems = relations.stream().map(this::toRelationItem).toList();
        List<EvidenceItem> evidenceItems = evidences.stream().map(this::toEvidenceItem).toList();
        return new PaperGraphDetailResponse(SCOPE_DRAFT, draft.getProjectId(), draft.getPaperId(),
                draft.getId(), draft.getApprovedFormalId(), draft.getStatus(), null,
                null, draft.getApprovedBy(), draft.getApprovedAt(), draft.getModelName(),
                isTrue(draft.getEditedByUser()), draft.getCreatedAt(), draft.getUpdatedAt(),
                parseMap(draft.getValidationJson()), nodeItems.size(), relationItems.size(),
                evidenceItems.size(), nodeItems, relationItems, evidenceItems);
    }

    private PaperGraphDetailResponse formalDetail(PaperGraphFormal formal) {
        List<PaperGraphFormalNode> nodes = formalNodes(formal.getId());
        List<PaperGraphFormalRelation> relations = formalRelations(formal.getId());
        List<PaperGraphFormalEvidence> evidences = formalEvidence(formal.getId());
        List<NodeItem> nodeItems = nodes.stream()
                .map(node -> toNodeItem(node, node.getOriginNodeId())).toList();
        List<RelationItem> relationItems = relations.stream().map(this::toRelationItem).toList();
        List<EvidenceItem> evidenceItems = evidences.stream().map(this::toEvidenceItem).toList();
        return new PaperGraphDetailResponse(SCOPE_FORMAL, formal.getProjectId(), formal.getPaperId(),
                formal.getApprovedDraftId(), formal.getId(), formal.getStatus(),
                formal.getRevision(), formal.getApprovedDraftId(), formal.getApprovedBy(),
                formal.getApprovedAt(), null, null, formal.getCreatedAt(), formal.getUpdatedAt(),
                null, nodeItems.size(), relationItems.size(), evidenceItems.size(),
                nodeItems, relationItems, evidenceItems);
    }

    private NodeItem toNodeItem(PaperGraphNode node, Long originNodeId) {
        return new NodeItem(node.getId(), node.getParentId(), node.getBoard(), node.getKnowledgeType(),
                node.getTitle(), node.getSummary(), node.getContent(), node.getClaimNature(),
                node.getMethodNature(), parseMap(node.getAttributesJson()), node.getConfidence(),
                isTrue(node.getNeedsConfirmation()), node.getSortOrder() == null ? 0 : node.getSortOrder(),
                originNodeId);
    }

    private NodeItem toNodeItem(PaperGraphFormalNode node, Long originNodeId) {
        return new NodeItem(node.getId(), node.getParentId(), node.getBoard(), node.getKnowledgeType(),
                node.getTitle(), node.getSummary(), node.getContent(), node.getClaimNature(),
                node.getMethodNature(), parseMap(node.getAttributesJson()), node.getConfidence(),
                isTrue(node.getNeedsConfirmation()), node.getSortOrder() == null ? 0 : node.getSortOrder(),
                originNodeId);
    }

    private RelationItem toRelationItem(PaperGraphRelation relation) {
        return new RelationItem(relation.getId(), relation.getSourceNodeId(), relation.getTargetNodeId(),
                relation.getRelationKind(), relation.getRelationType(), relation.getLabel(),
                relation.getDescription(), relation.getEvidenceNature(), relation.getConfidence(),
                isTrue(relation.getNeedsConfirmation()));
    }

    private RelationItem toRelationItem(PaperGraphFormalRelation relation) {
        return new RelationItem(relation.getId(), relation.getSourceNodeId(), relation.getTargetNodeId(),
                relation.getRelationKind(), relation.getRelationType(), relation.getLabel(),
                relation.getDescription(), relation.getEvidenceNature(), relation.getConfidence(),
                isTrue(relation.getNeedsConfirmation()));
    }

    private EvidenceItem toEvidenceItem(PaperGraphEvidence evidence) {
        return new EvidenceItem(evidence.getId(), evidence.getNodeId(), evidence.getRelationId(),
                evidence.getEvidenceNature(), evidence.getSourceKind(), evidence.getChunkId(),
                evidence.getPageNumber(), evidence.getSection(), evidence.getEvidenceText(),
                evidence.getReasoning(), evidence.getEvidenceLevel(), isTrue(evidence.getNeedsConfirmation()));
    }

    private EvidenceItem toEvidenceItem(PaperGraphFormalEvidence evidence) {
        return new EvidenceItem(evidence.getId(), evidence.getNodeId(), evidence.getRelationId(),
                evidence.getEvidenceNature(), evidence.getSourceKind(), evidence.getChunkId(),
                evidence.getPageNumber(), evidence.getSection(), evidence.getEvidenceText(),
                evidence.getReasoning(), evidence.getEvidenceLevel(), isTrue(evidence.getNeedsConfirmation()));
    }

    private PaperGraphChangeLogResponse toChangeResponse(PaperGraphChangeLog row) {
        return new PaperGraphChangeLogResponse(row.getId(), row.getDraftId(), row.getFormalId(),
                row.getTargetScope(), row.getTargetType(), row.getTargetId(), row.getAction(),
                row.getSummary(), JsonUtils.fromJson(row.getBeforeJson(), Object.class),
                JsonUtils.fromJson(row.getAfterJson(), Object.class), row.getActorId(),
                row.getCreatedAt());
    }

    // ------------------------------------------------------------------ 变更快照与日志

    private void logChange(Long projectId, Long paperId, Long draftId, Long formalId, String scope,
                           String targetType, Long targetId, String action, String summary,
                           Object before, Object after, Long actorId) {
        PaperGraphChangeLog row = new PaperGraphChangeLog();
        row.setProjectId(projectId);
        row.setPaperId(paperId);
        row.setDraftId(draftId);
        row.setFormalId(formalId);
        row.setTargetScope(scope);
        row.setTargetType(targetType);
        row.setTargetId(targetId);
        row.setAction(action);
        row.setSummary(truncate(summary, MAX_NOTE));
        row.setBeforeJson(before == null ? null : JsonUtils.toJson(before));
        row.setAfterJson(after == null ? null : JsonUtils.toJson(after));
        row.setActorId(actorId);
        changeLogMapper.insert(row);
    }

    private Map<String, Object> nodeState(PaperGraphNode node) {
        return nodeState(node.getId(), node.getParentId(), node.getBoard(), node.getKnowledgeType(),
                node.getTitle(), node.getSummary(), node.getContent(), node.getClaimNature(),
                node.getMethodNature(), node.getAttributesJson(), node.getNeedsConfirmation(),
                node.getSortOrder());
    }

    private Map<String, Object> formalNodeState(PaperGraphFormalNode node) {
        return nodeState(node.getId(), node.getParentId(), node.getBoard(), node.getKnowledgeType(),
                node.getTitle(), node.getSummary(), node.getContent(), node.getClaimNature(),
                node.getMethodNature(), node.getAttributesJson(), node.getNeedsConfirmation(),
                node.getSortOrder());
    }

    private Map<String, Object> nodeState(Long id, Long parentId, String board, String knowledgeType,
                                          String title, String summary, String content,
                                          String claimNature, String methodNature,
                                          String attributesJson, Integer needsConfirmation,
                                          Integer sortOrder) {
        Map<String, Object> state = new LinkedHashMap<>();
        state.put("id", id);
        state.put("parentId", parentId);
        state.put("board", board);
        state.put("knowledgeType", knowledgeType);
        state.put("title", title);
        state.put("summary", summary);
        state.put("content", content);
        state.put("claimNature", claimNature);
        state.put("methodNature", methodNature);
        state.put("attributes", attributesJson == null || attributesJson.isBlank()
                ? null : JsonUtils.fromJson(attributesJson, Object.class));
        state.put("needsConfirmation", isTrue(needsConfirmation));
        state.put("sortOrder", sortOrder);
        return state;
    }

    private Map<String, Object> relationState(PaperGraphRelation relation) {
        return relationState(relation.getId(), relation.getSourceNodeId(), relation.getTargetNodeId(),
                relation.getRelationKind(), relation.getRelationType(), relation.getLabel(),
                relation.getDescription(), relation.getEvidenceNature(), relation.getConfidence(),
                relation.getNeedsConfirmation());
    }

    private Map<String, Object> formalRelationState(PaperGraphFormalRelation relation) {
        return relationState(relation.getId(), relation.getSourceNodeId(), relation.getTargetNodeId(),
                relation.getRelationKind(), relation.getRelationType(), relation.getLabel(),
                relation.getDescription(), relation.getEvidenceNature(), relation.getConfidence(),
                relation.getNeedsConfirmation());
    }

    private Map<String, Object> relationState(Long id, Long sourceId, Long targetId, String kind,
                                              String type, String label, String description,
                                              String evidenceNature, BigDecimal confidence,
                                              Integer needsConfirmation) {
        Map<String, Object> state = new LinkedHashMap<>();
        state.put("id", id);
        state.put("sourceNodeId", sourceId);
        state.put("targetNodeId", targetId);
        state.put("relationKind", kind);
        state.put("relationType", type);
        state.put("label", label);
        state.put("description", description);
        state.put("evidenceNature", evidenceNature);
        state.put("confidence", confidence);
        state.put("needsConfirmation", isTrue(needsConfirmation));
        return state;
    }

    private Map<String, Object> evidenceState(PaperGraphEvidence evidence) {
        return evidenceState(evidence.getId(), evidence.getNodeId(), evidence.getRelationId(),
                evidence.getEvidenceNature(), evidence.getSourceKind(), evidence.getChunkId(),
                evidence.getPageNumber(), evidence.getSection(), evidence.getEvidenceText(),
                evidence.getReasoning(), evidence.getEvidenceLevel(), evidence.getNeedsConfirmation());
    }

    private Map<String, Object> formalEvidenceState(PaperGraphFormalEvidence evidence) {
        return evidenceState(evidence.getId(), evidence.getNodeId(), evidence.getRelationId(),
                evidence.getEvidenceNature(), evidence.getSourceKind(), evidence.getChunkId(),
                evidence.getPageNumber(), evidence.getSection(), evidence.getEvidenceText(),
                evidence.getReasoning(), evidence.getEvidenceLevel(), evidence.getNeedsConfirmation());
    }

    private Map<String, Object> evidenceState(Long id, Long nodeId, Long relationId, String nature,
                                              String sourceKind, Long chunkId, Integer pageNumber,
                                              String section, String evidenceText, String reasoning,
                                              String evidenceLevel, Integer needsConfirmation) {
        Map<String, Object> state = new LinkedHashMap<>();
        state.put("id", id);
        state.put("nodeId", nodeId);
        state.put("relationId", relationId);
        state.put("evidenceNature", nature);
        state.put("sourceKind", sourceKind);
        state.put("chunkId", chunkId);
        state.put("pageNumber", pageNumber);
        state.put("section", section);
        state.put("evidenceText", evidenceText);
        state.put("reasoning", reasoning);
        state.put("evidenceLevel", evidenceLevel);
        state.put("needsConfirmation", isTrue(needsConfirmation));
        return state;
    }

    // ------------------------------------------------------------------ 通用辅助

    private boolean isFixedNode(String knowledgeType) {
        return PaperGraphSchema.TYPE_PAPER.equals(knowledgeType)
                || PaperGraphSchema.TYPE_BOARD.equals(knowledgeType);
    }

    private boolean isDeleted(Long deleted) {
        return deleted != null && deleted != 0L;
    }

    private boolean isTrue(Integer value) {
        return value != null && value != 0;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parseMap(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        Map<String, Object> parsed = JsonUtils.fromJson(json, Map.class);
        return parsed == null ? Map.of() : parsed;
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
}
