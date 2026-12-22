package com.researchos.crosspaper;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.researchos.audit.AuditService;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.common.util.JsonUtils;
import com.researchos.crosspaper.CrossPaperTextNormalizer.Standardized;
import com.researchos.crosspaper.CrossPaperTextNormalizer.VariantInfo;
import com.researchos.crosspaper.dto.CrossPaperDtos.MatchTaskResponse;
import com.researchos.crosspaper.mapper.CrossPaperEntityMapper;
import com.researchos.crosspaper.mapper.CrossPaperMappingMapper;
import com.researchos.crosspaper.mapper.CrossPaperTaskMapper;
import com.researchos.literature.Paper;
import com.researchos.literature.ProjectPaper;
import com.researchos.literature.mapper.PaperMapper;
import com.researchos.literature.mapper.ProjectPaperMapper;
import com.researchos.model.EffectiveModelResolver;
import com.researchos.model.PromptTemplates;
import com.researchos.observability.ModelCallContext;
import com.researchos.papergraph.PaperGraphFormal;
import com.researchos.papergraph.PaperGraphFormalEvidence;
import com.researchos.papergraph.PaperGraphFormalNode;
import com.researchos.papergraph.mapper.PaperGraphFormalEvidenceMapper;
import com.researchos.papergraph.mapper.PaperGraphFormalMapper;
import com.researchos.papergraph.mapper.PaperGraphFormalNodeMapper;
import com.researchos.project.ProjectAccessGuard;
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
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 跨论文知识关联自动匹配与增量更新（执行步骤阶段二/四）：
 * 标准化 → 候选召回 → AI 语境判定 → 规则校验 → 置信度处理 → 写入独立映射索引。
 * 不重建、不合并、不修改任何原始单篇论文图谱节点与证据；低置信度候选不建立关联。
 */
@Service
public class CrossPaperMatchService {

    private static final Logger log = LoggerFactory.getLogger(CrossPaperMatchService.class);

    public static final String TASK_TYPE = "CROSS_PAPER_MATCH";
    public static final String STATUS_PENDING = "PENDING";
    public static final String STATUS_RUNNING = "RUNNING";
    public static final String STATUS_SUCCESS = "SUCCESS";
    public static final String STATUS_FAILED = "FAILED";

    public static final String MATCH_SAME_ENTITY = "SAME_ENTITY";
    public static final String MATCH_FAMILY_MEMBER = "FAMILY_MEMBER";
    public static final String MATCH_VERSION_VARIANT = "VERSION_VARIANT";

    public static final String LEVEL_SPECIFIC = "SPECIFIC";
    public static final String LEVEL_FAMILY = "FAMILY";

    private static final double SAME_ENTITY_THRESHOLD = 0.75d;
    private static final double FAMILY_THRESHOLD = 0.65d;
    private static final double EXACT_FALLBACK_CONFIDENCE = 0.85d;
    private static final int MAX_CANDIDATES = 6;
    private static final int MAX_DEFINITION = 1000;
    private static final int MAX_REASON = 900;

    private final ProjectAccessGuard accessGuard;
    private final ProjectPaperMapper projectPaperMapper;
    private final PaperMapper paperMapper;
    private final PaperGraphFormalMapper formalMapper;
    private final PaperGraphFormalNodeMapper formalNodeMapper;
    private final PaperGraphFormalEvidenceMapper formalEvidenceMapper;
    private final CrossPaperEntityMapper entityMapper;
    private final CrossPaperMappingMapper mappingMapper;
    private final CrossPaperTaskMapper crossTaskMapper;
    private final TaskService taskService;
    private final EffectiveModelResolver modelResolver;
    private final PromptTemplates promptTemplates;
    private final QuotaService quotaService;
    private final AuditService auditService;
    private final TransactionTemplate transactionTemplate;

    public CrossPaperMatchService(ProjectAccessGuard accessGuard,
                                  ProjectPaperMapper projectPaperMapper, PaperMapper paperMapper,
                                  PaperGraphFormalMapper formalMapper,
                                  PaperGraphFormalNodeMapper formalNodeMapper,
                                  PaperGraphFormalEvidenceMapper formalEvidenceMapper,
                                  CrossPaperEntityMapper entityMapper,
                                  CrossPaperMappingMapper mappingMapper,
                                  CrossPaperTaskMapper crossTaskMapper,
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
        this.formalEvidenceMapper = formalEvidenceMapper;
        this.entityMapper = entityMapper;
        this.mappingMapper = mappingMapper;
        this.crossTaskMapper = crossTaskMapper;
        this.taskService = taskService;
        this.modelResolver = modelResolver;
        this.promptTemplates = promptTemplates;
        this.quotaService = quotaService;
        this.auditService = auditService;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    // ------------------------------------------------------------------ 任务入口

    /** 单篇正式图谱审核通过后自动触发增量匹配；失败只记日志，不影响审核主流程 */
    public void triggerForPaper(Long projectId, Long paperId, Long userId) {
        if (projectId == null || paperId == null) {
            return;
        }
        try {
            enqueue(projectId, userId, paperId, "PAPER");
        } catch (RuntimeException ex) {
            log.warn("自动触发跨论文知识关联任务失败 projectId={} paperId={}: {}",
                    projectId, paperId, ex.getMessage());
        }
    }

    /** 手动发起匹配（缺省处理项目内全部未映射节点；传 paperId 时只处理该论文增量） */
    public MatchTaskResponse requestMatch(Long projectId, Long userId, String roleCode, Long paperId) {
        accessGuard.require(projectId, userId, roleCode);
        if (paperId != null) {
            requirePaperInProject(projectId, paperId);
        }
        return enqueue(projectId, userId, paperId, paperId == null ? "PROJECT" : "PAPER");
    }

    /**
     * 生成多文献比较报告前调用：确保所选论文的正式图谱节点已完成跨论文关联映射。
     * 缺失映射时自动触发增量任务并等待任务结束（有界等待），失败不抛异常，由调用方按已有映射继续。
     */
    public void ensureMappingsForPapers(Long projectId, Long userId, String roleCode,
                                        List<Long> paperIds) {
        if (projectId == null || paperIds == null || paperIds.isEmpty()) {
            return;
        }
        try {
            Long entityCount = entityMapper.selectCount(new LambdaQueryWrapper<CrossPaperEntity>()
                    .eq(CrossPaperEntity::getProjectId, projectId)
                    .eq(CrossPaperEntity::getDeleted, 0L));
            List<Long> missingPapers = new ArrayList<>();
            for (Long paperId : paperIds) {
                if (hasMissingMappings(projectId, paperId)) {
                    missingPapers.add(paperId);
                }
            }
            if (!missingPapers.isEmpty()) {
                if (entityCount == null || entityCount == 0) {
                    enqueue(projectId, userId, null, "PROJECT");
                } else {
                    for (Long paperId : missingPapers) {
                        enqueue(projectId, userId, paperId, "PAPER");
                    }
                }
            }
            long deadline = System.currentTimeMillis() + 90_000L;
            while (System.currentTimeMillis() < deadline && hasActiveTaskForPapers(projectId, paperIds)) {
                try {
                    Thread.sleep(500L);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        } catch (RuntimeException ex) {
            log.warn("生成比较报告前准备跨论文关联失败，将按已有图谱与映射继续 projectId={}: {}",
                    projectId, ex.getMessage());
        }
    }

    private boolean hasMissingMappings(Long projectId, Long paperId) {
        List<PaperGraphFormal> formals = formalMapper.selectList(new LambdaQueryWrapper<PaperGraphFormal>()
                .eq(PaperGraphFormal::getProjectId, projectId)
                .eq(PaperGraphFormal::getPaperId, paperId)
                .eq(PaperGraphFormal::getStatus, "ACTIVE")
                .eq(PaperGraphFormal::getDeleted, 0L)
                .orderByDesc(PaperGraphFormal::getId)
                .last("LIMIT 1"));
        if (formals.isEmpty()) {
            return false;
        }
        PaperGraphFormal formal = formals.get(0);
        List<PaperGraphFormalNode> nodes = formalNodeMapper.selectList(
                new LambdaQueryWrapper<PaperGraphFormalNode>()
                        .eq(PaperGraphFormalNode::getFormalId, formal.getId())
                        .eq(PaperGraphFormalNode::getDeleted, 0L));
        for (PaperGraphFormalNode node : nodes) {
            if (CrossPaperTextNormalizer.isSupportedType(node.getKnowledgeType())
                    && !isUpToDate(projectId, formal, node)) {
                return true;
            }
        }
        return false;
    }

    private boolean hasActiveTaskForPapers(Long projectId, List<Long> paperIds) {
        Long count = crossTaskMapper.selectCount(new LambdaQueryWrapper<CrossPaperTask>()
                .eq(CrossPaperTask::getProjectId, projectId)
                .eq(CrossPaperTask::getDeleted, 0L)
                .in(CrossPaperTask::getStatus, List.of(STATUS_PENDING, STATUS_RUNNING))
                .and(wrapper -> wrapper.in(CrossPaperTask::getPaperId, paperIds)
                        .or().isNull(CrossPaperTask::getPaperId)));
        return count != null && count > 0;
    }

    private MatchTaskResponse enqueue(Long projectId, Long userId, Long paperId, String scope) {
        LambdaQueryWrapper<CrossPaperTask> wrapper = new LambdaQueryWrapper<CrossPaperTask>()
                .eq(CrossPaperTask::getProjectId, projectId)
                .eq(CrossPaperTask::getDeleted, 0L)
                .in(CrossPaperTask::getStatus, List.of(STATUS_PENDING, STATUS_RUNNING));
        if (paperId != null) {
            wrapper.and(w -> w.eq(CrossPaperTask::getPaperId, paperId)
                    .or().isNull(CrossPaperTask::getPaperId));
        }
        List<CrossPaperTask> active = crossTaskMapper.selectList(wrapper.last("LIMIT 1"));
        if (!active.isEmpty()) {
            CrossPaperTask existing = active.get(0);
            return toResponse(existing);
        }
        CrossPaperTask task = new CrossPaperTask();
        task.setProjectId(projectId);
        task.setPaperId(paperId);
        task.setScope(scope);
        task.setStatus(STATUS_PENDING);
        task.setProcessedCount(0);
        task.setMatchedCount(0);
        task.setFailedCount(0);
        task.setCreatedBy(userId);
        task.setUpdatedBy(userId);
        crossTaskMapper.insert(task);

        Long modelProfileId = null;
        try {
            modelProfileId = modelResolver.resolveProfileId(userId, null, projectId, null);
        } catch (RuntimeException ex) {
            log.warn("解析跨论文匹配模型快照失败，使用平台默认 projectId={}: {}", projectId, ex.getMessage());
        }
        TaskRecord bizTask = taskService.createCrossPaperMatchTask(projectId, userId, task.getId(), modelProfileId);
        crossTaskMapper.update(null, new LambdaUpdateWrapper<CrossPaperTask>()
                .eq(CrossPaperTask::getId, task.getId())
                .set(CrossPaperTask::getTaskId, bizTask.getId())
                .set(CrossPaperTask::getUpdatedBy, userId));
        task.setTaskId(bizTask.getId());
        return toResponse(task);
    }

    private MatchTaskResponse toResponse(CrossPaperTask task) {
        return new MatchTaskResponse(task.getId(), task.getTaskId(), task.getProjectId(),
                task.getPaperId(), task.getScope(), task.getStatus());
    }

    // ------------------------------------------------------------------ 执行主链路

    public void execute(TaskRecord task) {
        Long crossTaskId = task.getBusinessId();
        CrossPaperTask crossTask = crossTaskId == null ? null : crossTaskMapper.selectById(crossTaskId);
        if (crossTask == null || isDeleted(crossTask.getDeleted())) {
            throw new BusinessException(ResultCode.NOT_FOUND, "跨论文知识关联任务不存在");
        }
        Long projectId = crossTask.getProjectId();
        Long userId = task.getUserId() == null ? task.getCreatedBy() : task.getUserId();
        LocalDateTime now = LocalDateTime.now();
        crossTaskMapper.update(null, new LambdaUpdateWrapper<CrossPaperTask>()
                .eq(CrossPaperTask::getId, crossTaskId)
                .set(CrossPaperTask::getStatus, STATUS_RUNNING)
                .set(CrossPaperTask::getErrorMessage, null)
                .set(CrossPaperTask::getStartedAt, now)
                .set(CrossPaperTask::getUpdatedBy, userId));
        ModelCallContext.open(userId, null, task.getId(), "CROSS_PAPER_MATCH");

        int processed = 0;
        int matched = 0;
        int failed = 0;
        int[] aiCalls = new int[]{0};
        try {
            EffectiveModelResolver.ResolvedModel model =
                    modelResolver.resolveSnapshot(userId, task.getModelProfileId());
            List<PaperGraphFormal> formals = formalMapper.selectList(new LambdaQueryWrapper<PaperGraphFormal>()
                    .eq(PaperGraphFormal::getProjectId, projectId)
                    .eq(PaperGraphFormal::getStatus, "ACTIVE")
                    .eq(PaperGraphFormal::getDeleted, 0L)
                    .orderByAsc(PaperGraphFormal::getPaperId));
            List<PaperGraphFormal> targets = selectTargetFormals(projectId, crossTask, formals);
            Map<Long, String> paperTitles = new LinkedHashMap<>();
            for (PaperGraphFormal formal : targets) {
                List<PaperGraphFormalNode> nodes = formalNodeMapper.selectList(
                        new LambdaQueryWrapper<PaperGraphFormalNode>()
                                .eq(PaperGraphFormalNode::getFormalId, formal.getId())
                                .eq(PaperGraphFormalNode::getDeleted, 0L)
                                .orderByAsc(PaperGraphFormalNode::getId));
                String paperTitle = paperTitle(paperTitles, formal.getPaperId());
                for (PaperGraphFormalNode node : nodes) {
                    if (!CrossPaperTextNormalizer.isSupportedType(node.getKnowledgeType())) {
                        continue;
                    }
                    if (isUpToDate(projectId, formal, node)) {
                        continue;
                    }
                    processed++;
                    try {
                        boolean mapped = processNode(projectId, formal, node, paperTitle, model, userId,
                                aiCalls);
                        if (mapped) {
                            matched++;
                        }
                    } catch (RuntimeException ex) {
                        failed++;
                        log.warn("跨论文知识关联处理节点失败 projectId={} paperId={} nodeId={} title={}: {}",
                                projectId, formal.getPaperId(), node.getId(), node.getTitle(), ex.getMessage());
                    }
                }
                taskService.updateProgress(task.getId(), Math.min(95, 10 + processed));
            }

            if (aiCalls[0] > 0) {
                try {
                    quotaService.consume(userId, "CROSS_PAPER_MATCH", 1,
                            "AI 自动匹配跨论文知识关联（" + matched + " 项映射）");
                } catch (RuntimeException ex) {
                    log.warn("跨论文匹配额度扣减失败，不阻断匹配结果 taskId={}: {}",
                            task.getId(), ex.getMessage());
                }
            }

            LocalDateTime finished = LocalDateTime.now();
            crossTaskMapper.update(null, new LambdaUpdateWrapper<CrossPaperTask>()
                    .eq(CrossPaperTask::getId, crossTaskId)
                    .set(CrossPaperTask::getStatus, STATUS_SUCCESS)
                    .set(CrossPaperTask::getProcessedCount, processed)
                    .set(CrossPaperTask::getMatchedCount, matched)
                    .set(CrossPaperTask::getFailedCount, failed)
                    .set(CrossPaperTask::getFinishedAt, finished)
                    .set(CrossPaperTask::getUpdatedBy, userId));
            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("crossTaskId", crossTaskId);
            detail.put("processed", processed);
            detail.put("matched", matched);
            detail.put("failed", failed);
            auditService.record(userId, "CROSS_PAPER_MATCH", "PROJECT", projectId, detail);
            log.info("跨论文知识关联任务完成 taskId={} crossTaskId={} projectId={} paperId={} processed={} matched={} failed={}",
                    task.getId(), crossTaskId, projectId, crossTask.getPaperId(), processed, matched, failed);
        } catch (RuntimeException ex) {
            updateFailed(crossTaskId, userId, ex.getMessage());
            throw ex;
        } finally {
            ModelCallContext.clear();
        }
    }

    /**
     * 增量范围：
     * - 项目范围任务处理全部正式图谱；
     * - 论文增量任务只处理该论文的未映射/变更节点；
     * - 若项目内尚无任何共同实体（首次建立索引）且存在多篇正式图谱，则一次性初始化全部论文，
     *   避免历史单篇图谱在首次点击节点时无法找到其他论文。
     */
    private List<PaperGraphFormal> selectTargetFormals(Long projectId, CrossPaperTask crossTask,
                                                       List<PaperGraphFormal> formals) {
        Long paperId = crossTask.getPaperId();
        if (paperId == null) {
            return formals;
        }
        Long entityCount = entityMapper.selectCount(new LambdaQueryWrapper<CrossPaperEntity>()
                .eq(CrossPaperEntity::getProjectId, projectId)
                .eq(CrossPaperEntity::getDeleted, 0L));
        if (entityCount != null && entityCount > 0) {
            return formals.stream().filter(item -> paperId.equals(item.getPaperId())).toList();
        }
        return formals;
    }

    private boolean isUpToDate(Long projectId, PaperGraphFormal formal, PaperGraphFormalNode node) {
        List<CrossPaperMapping> mappings = mappingMapper.selectList(new LambdaQueryWrapper<CrossPaperMapping>()
                .eq(CrossPaperMapping::getProjectId, projectId)
                .eq(CrossPaperMapping::getPaperId, formal.getPaperId())
                .eq(CrossPaperMapping::getNodeId, node.getId())
                .eq(CrossPaperMapping::getDeleted, 0L)
                .last("LIMIT 1"));
        if (mappings.isEmpty()) {
            return false;
        }
        CrossPaperMapping mapping = mappings.get(0);
        if (mapping.getFormalId() == null || !mapping.getFormalId().equals(formal.getId())) {
            softDeleteMapping(mapping);
            return false;
        }
        boolean sameTitle = safeEquals(mapping.getNodeTitle(), node.getTitle());
        boolean sameType = safeEquals(mapping.getNodeType(), node.getKnowledgeType());
        if (sameTitle && sameType) {
            CrossPaperEntity entity = entityMapper.selectById(mapping.getEntityId());
            if (entity != null && !isDeleted(entity.getDeleted())) {
                return true;
            }
        }
        softDeleteMapping(mapping);
        return false;
    }

    private void softDeleteMapping(CrossPaperMapping mapping) {
        mappingMapper.update(null, new LambdaUpdateWrapper<CrossPaperMapping>()
                .eq(CrossPaperMapping::getId, mapping.getId())
                .setSql("deleted = id"));
    }

    // ------------------------------------------------------------------ 单节点匹配

    private boolean processNode(Long projectId, PaperGraphFormal formal, PaperGraphFormalNode node,
                                String paperTitle, EffectiveModelResolver.ResolvedModel model,
                                Long userId, int[] aiCalls) {
        Standardized standardized = CrossPaperTextNormalizer.standardizeName(node.getTitle());
        if (standardized.key().isEmpty()) {
            return false;
        }
        String category = CrossPaperTextNormalizer.categoryOf(node.getKnowledgeType());
        List<PaperGraphFormalEvidence> evidences = evidenceForNode(node.getFormalId(), node.getId());
        String definition = definitionOf(node);
        NodeContext context = new NodeContext(projectId, formal, node, paperTitle, standardized, category,
                definition, evidences);

        List<Candidate> candidates = recallCandidates(projectId, context);
        if (candidates.isEmpty()) {
            transactionTemplate.execute(tx -> {
                CrossPaperEntity entity = createSpecificEntity(context, null, standardized.canonicalName(),
                        standardized.aliases(), definition, node.getKnowledgeType(), null, true, userId);
                insertMapping(context, entity.getId(), MATCH_SAME_ENTITY, 0.90d,
                        "项目内暂无相近知识实体，为当前原始节点建立新的共同知识实体");
                return null;
            });
            return true;
        }

        MatchAiResult aiResult = callMatchModel(model, context, candidates, aiCalls);
        List<Decision> decisions = aiResult == null ? null : aiResult.decisions();

        Map<Long, Candidate> candidateById = new LinkedHashMap<>();
        for (Candidate candidate : candidates) {
            candidateById.put(candidate.entity().getId(), candidate);
        }

        Decision accepted = null;
        if (decisions != null) {
            accepted = selectAccepted(decisions, candidateById, context);
        } else {
            // 模型不可用或输出不可解析：仅对规范化名称/别名完全一致的候选建立同一实体关联
            Candidate exact = candidates.stream()
                    .filter(Candidate::exact)
                    .findFirst().orElse(null);
            if (exact != null) {
                accepted = new Decision(exact.entity().getId(), MATCH_SAME_ENTITY,
                        EXACT_FALLBACK_CONFIDENCE, "规则匹配：规范名称或别名一致（模型不可用，仅建立完全一致关联）", null);
                aiResult = null;
            }
        }

        if (accepted == null) {
            String canonicalName = aiResult != null && aiResult.canonicalName() != null
                    && !aiResult.canonicalName().isBlank()
                    ? CrossPaperTextNormalizer.cleanTitle(aiResult.canonicalName())
                    : standardized.canonicalName();
            List<String> aliases = new ArrayList<>(standardized.aliases());
            if (aiResult != null && aiResult.aliases() != null) {
                for (String alias : aiResult.aliases()) {
                    if (alias != null && !alias.isBlank() && !aliases.contains(alias.trim())) {
                        aliases.add(alias.trim());
                    }
                }
            }
            final String finalCanonical = canonicalName;
            final List<String> finalAliases = aliases;
            transactionTemplate.execute(tx -> {
                CrossPaperEntity entity = createSpecificEntity(context, null, finalCanonical,
                        finalAliases, definition, node.getKnowledgeType(), null, true, userId);
                insertMapping(context, entity.getId(), MATCH_SAME_ENTITY, 0.86d,
                        "AI 语境判定未找到同一实体或同体系成员，建立独立共同知识实体");
                return null;
            });
            return true;
        }

        final Decision finalDecision = accepted;
        Candidate chosen = candidateById.get(accepted.entityId());
        transactionTemplate.execute(tx -> {
            applyDecision(context, chosen, finalDecision, userId);
            return null;
        });
        return true;
    }

    private Decision selectAccepted(List<Decision> decisions, Map<Long, Candidate> candidateById,
                                    NodeContext context) {
        Decision best = null;
        for (Decision raw : decisions) {
            if (raw.entityId() == null || raw.relation() == null) {
                continue;
            }
            Candidate candidate = candidateById.get(raw.entityId());
            if (candidate == null) {
                continue;
            }
            CrossPaperEntity entity = candidate.entity();
            if (!context.category().equals(entity.getKnowledgeCategory())) {
                continue;
            }
            String relation = raw.relation().trim().toUpperCase(Locale.ROOT);
            double confidence = raw.confidence();
            if (confidence <= 0 || confidence > 1) {
                confidence = Math.min(Math.max(confidence, 0), 1);
            }
            if (confidence < FAMILY_THRESHOLD) {
                continue;
            }
            String reason = raw.reason() == null ? "" : raw.reason().trim();
            String familyName = raw.familyName() == null ? null : raw.familyName().trim();
            if (MATCH_SAME_ENTITY.equals(relation)) {
                if (confidence < SAME_ENTITY_THRESHOLD) {
                    continue;
                }
                // 规则校验：版本/变体标识不同不得判为同一具体实体
                VariantInfo nodeVariant = CrossPaperTextNormalizer.parseVariant(context.node().getTitle());
                VariantInfo entityVariant = CrossPaperTextNormalizer.parseVariant(entity.getCanonicalName());
                boolean versionConflict = nodeVariant.hasVariant() && entityVariant.hasVariant()
                        && !nodeVariant.variant().equalsIgnoreCase(entityVariant.variant());
                if (versionConflict) {
                    relation = MATCH_VERSION_VARIANT;
                    confidence = Math.min(confidence, 0.85d);
                    reason = (reason.isEmpty() ? "" : reason + "；")
                            + "规则校验：版本标识不同（" + nodeVariant.variant() + " / "
                            + entityVariant.variant() + "），改为同体系版本变体关联";
                }
            } else if (MATCH_FAMILY_MEMBER.equals(relation) || MATCH_VERSION_VARIANT.equals(relation)) {
                if (confidence < FAMILY_THRESHOLD) {
                    continue;
                }
                if (context.standardized().key().equals(entity.getCanonicalKey())) {
                    relation = MATCH_SAME_ENTITY;
                    confidence = Math.max(confidence, SAME_ENTITY_THRESHOLD);
                }
            } else {
                continue;
            }
            Decision normalized = new Decision(entity.getId(), relation, confidence, reason, familyName);
            if (best == null || normalized.confidence() > best.confidence()) {
                best = normalized;
            }
        }
        return best;
    }

    private void applyDecision(NodeContext context, Candidate candidate, Decision decision, Long userId) {
        CrossPaperEntity entity = candidate.entity();
        Long projectId = context.projectId();
        if (MATCH_SAME_ENTITY.equals(decision.relation())) {
            List<String> aliases = mergeAliases(entity, context.standardized().aliases());
            entityMapper.update(null, new LambdaUpdateWrapper<CrossPaperEntity>()
                    .eq(CrossPaperEntity::getId, entity.getId())
                    .set(CrossPaperEntity::getAliasesJson, aliasJson(aliases))
                    .set(CrossPaperEntity::getDefinition,
                            entity.getDefinition() == null || entity.getDefinition().isBlank()
                                    ? context.definition() : entity.getDefinition())
                    .set(CrossPaperEntity::getUpdatedBy, userId));
            insertMapping(context, entity.getId(), MATCH_SAME_ENTITY, decision.confidence(),
                    decision.reason());
            return;
        }
        // 同体系成员/版本变体：建立或复用体系节点，不把体系节点伪装成原论文事实
        CrossPaperEntity family = resolveFamily(context, entity, decision, userId);
        CrossPaperEntity specific;
        if (LEVEL_FAMILY.equals(entity.getEntityLevel()) && family.getId() != null
                && family.getId().equals(entity.getId())) {
            specific = createSpecificEntity(context, family.getId(), context.standardized().canonicalName(),
                    context.standardized().aliases(), context.definition(), entity.getKnowledgeType(),
                    context.node().getKnowledgeType(), true, userId);
        } else {
            if (entity.getParentEntityId() == null) {
                entityMapper.update(null, new LambdaUpdateWrapper<CrossPaperEntity>()
                        .eq(CrossPaperEntity::getId, entity.getId())
                        .set(CrossPaperEntity::getParentEntityId, family.getId())
                        .set(CrossPaperEntity::getUpdatedBy, userId));
            }
            specific = createSpecificEntity(context, family.getId(), context.standardized().canonicalName(),
                    context.standardized().aliases(), context.definition(), entity.getKnowledgeType(),
                    context.node().getKnowledgeType(), true, userId);
        }
        String matchType = MATCH_VERSION_VARIANT.equals(decision.relation())
                ? MATCH_VERSION_VARIANT : MATCH_FAMILY_MEMBER;
        insertMapping(context, specific.getId(), matchType, decision.confidence(), decision.reason());
    }

    private CrossPaperEntity resolveFamily(NodeContext context, CrossPaperEntity candidate,
                                           Decision decision, Long userId) {
        if (candidate.getParentEntityId() != null) {
            CrossPaperEntity existingFamily = entityMapper.selectById(candidate.getParentEntityId());
            if (existingFamily != null && !isDeleted(existingFamily.getDeleted())
                    && LEVEL_FAMILY.equals(existingFamily.getEntityLevel())) {
                return existingFamily;
            }
        }
        if (LEVEL_FAMILY.equals(candidate.getEntityLevel())) {
            return candidate;
        }
        String familyName = decision.familyName();
        if (familyName == null || familyName.isBlank()) {
            VariantInfo variant = CrossPaperTextNormalizer.parseVariant(candidate.getCanonicalName());
            familyName = variant.hasVariant() ? variant.baseName() : candidate.getCanonicalName();
        }
        familyName = CrossPaperTextNormalizer.cleanTitle(familyName);
        String familyKey = CrossPaperTextNormalizer.normalizeKey(familyName);
        List<CrossPaperEntity> existing = entityMapper.selectList(new LambdaQueryWrapper<CrossPaperEntity>()
                .eq(CrossPaperEntity::getProjectId, context.projectId())
                .eq(CrossPaperEntity::getEntityLevel, LEVEL_FAMILY)
                .eq(CrossPaperEntity::getCanonicalKey, familyKey)
                .eq(CrossPaperEntity::getDeleted, 0L)
                .last("LIMIT 1"));
        if (!existing.isEmpty()) {
            return existing.get(0);
        }
        CrossPaperEntity family = new CrossPaperEntity();
        family.setProjectId(context.projectId());
        family.setCanonicalName(familyName);
        family.setCanonicalKey(familyKey);
        family.setKnowledgeCategory(context.category());
        family.setKnowledgeType(candidate.getKnowledgeType());
        family.setDefinition("共同知识体系（系统组织节点，由多篇论文实体归纳，不替代论文原文事实）");
        family.setEntityLevel(LEVEL_FAMILY);
        family.setAliasesJson(JsonUtils.toJson(List.of(familyName)));
        family.setCreatedBy(userId);
        family.setUpdatedBy(userId);
        entityMapper.insert(family);
        return family;
    }

    /**
     * 创建或复用具体实体。allowReuse=true 时同规范化键（含别名）已有具体实体则复用；
     * 若同名但 AI 判定与已有实体含义不同，则通过附加论文/节点标识生成独立区分键，避免错误合并。
     */
    private CrossPaperEntity createSpecificEntity(NodeContext context, Long familyId, String canonicalName,
                                                  List<String> aliases, String definition,
                                                  String knowledgeType, String rawKnowledgeType,
                                                  boolean preferReuse, Long userId) {
        String canonicalKey = CrossPaperTextNormalizer.normalizeKey(canonicalName);
        List<CrossPaperEntity> matches = entityMapper.selectList(new LambdaQueryWrapper<CrossPaperEntity>()
                .eq(CrossPaperEntity::getProjectId, context.projectId())
                .eq(CrossPaperEntity::getEntityLevel, LEVEL_SPECIFIC)
                .eq(CrossPaperEntity::getCanonicalKey, canonicalKey)
                .eq(CrossPaperEntity::getDeleted, 0L)
                .last("LIMIT 1"));
        if (!matches.isEmpty()) {
            CrossPaperEntity existing = matches.get(0);
            if (preferReuse) {
                List<String> merged = new ArrayList<>(aliases);
                merged.add(canonicalName);
                List<String> all = mergeAliases(existing, merged);
                if (familyId != null && existing.getParentEntityId() == null) {
                    entityMapper.update(null, new LambdaUpdateWrapper<CrossPaperEntity>()
                            .eq(CrossPaperEntity::getId, existing.getId())
                            .set(CrossPaperEntity::getParentEntityId, familyId)
                            .set(CrossPaperEntity::getAliasesJson, aliasJson(all))
                            .set(CrossPaperEntity::getUpdatedBy, userId));
                } else {
                    entityMapper.update(null, new LambdaUpdateWrapper<CrossPaperEntity>()
                            .eq(CrossPaperEntity::getId, existing.getId())
                            .set(CrossPaperEntity::getAliasesJson, aliasJson(all))
                            .set(CrossPaperEntity::getUpdatedBy, userId));
                }
                return existing;
            }
            canonicalKey = canonicalKey + "#p" + context.formal().getPaperId() + "n" + context.node().getId();
        }
        CrossPaperEntity entity = new CrossPaperEntity();
        entity.setProjectId(context.projectId());
        entity.setCanonicalName(CrossPaperTextNormalizer.truncate(canonicalName, 255));
        entity.setCanonicalKey(CrossPaperTextNormalizer.truncate(canonicalKey, 255));
        entity.setKnowledgeCategory(context.category());
        entity.setKnowledgeType(rawKnowledgeType != null && !rawKnowledgeType.isBlank()
                ? rawKnowledgeType : knowledgeType);
        entity.setDefinition(CrossPaperTextNormalizer.truncate(definition, MAX_DEFINITION));
        entity.setEntityLevel(LEVEL_SPECIFIC);
        entity.setAliasesJson(aliasJson(aliases));
        entity.setParentEntityId(familyId);
        entity.setCreatedBy(userId);
        entity.setUpdatedBy(userId);
        entityMapper.insert(entity);
        return entity;
    }

    private void insertMapping(NodeContext context, Long entityId, String matchType,
                               double confidence, String reason) {
        CrossPaperMapping mapping = new CrossPaperMapping();
        mapping.setProjectId(context.projectId());
        mapping.setEntityId(entityId);
        mapping.setPaperId(context.formal().getPaperId());
        mapping.setFormalId(context.formal().getId());
        mapping.setNodeId(context.node().getId());
        mapping.setNodeTitle(CrossPaperTextNormalizer.truncate(context.node().getTitle(), 255));
        mapping.setNodeType(context.node().getKnowledgeType());
        mapping.setMatchType(matchType);
        mapping.setConfidence(BigDecimal.valueOf(confidence).setScale(3, RoundingMode.HALF_UP));
        mapping.setMatchReason(CrossPaperTextNormalizer.truncate(reason == null ? "" : reason, MAX_REASON));
        mapping.setEvidenceReference(evidenceReference(context.evidences()));
        mapping.setCreatedBy(context.node().getCreatedBy());
        mapping.setUpdatedBy(context.node().getUpdatedBy());
        mappingMapper.insert(mapping);
    }

    // ------------------------------------------------------------------ 候选召回

    private List<Candidate> recallCandidates(Long projectId, NodeContext context) {
        List<CrossPaperEntity> entities = entityMapper.selectList(new LambdaQueryWrapper<CrossPaperEntity>()
                .eq(CrossPaperEntity::getProjectId, projectId)
                .eq(CrossPaperEntity::getKnowledgeCategory, context.category())
                .eq(CrossPaperEntity::getDeleted, 0L)
                .orderByAsc(CrossPaperEntity::getId));
        Set<String> nodeAliasKeys = new LinkedHashSet<>();
        nodeAliasKeys.add(context.standardized().key());
        for (String alias : context.standardized().aliases()) {
            nodeAliasKeys.add(CrossPaperTextNormalizer.normalizeKey(alias));
        }
        VariantInfo nodeVariant = CrossPaperTextNormalizer.parseVariant(context.node().getTitle());
        List<Candidate> candidates = new ArrayList<>();
        for (CrossPaperEntity entity : entities) {
            Set<String> entityKeys = entityKeys(entity);
            boolean exact = false;
            for (String key : nodeAliasKeys) {
                if (!key.isEmpty() && entityKeys.contains(key)) {
                    exact = true;
                    break;
                }
            }
            double score = 0d;
            if (exact) {
                score = 1d;
            } else {
                VariantInfo entityVariant = CrossPaperTextNormalizer.parseVariant(entity.getCanonicalName());
                boolean familyMatch = LEVEL_FAMILY.equals(entity.getEntityLevel())
                        && entity.getCanonicalKey().equals(nodeVariant.baseKey()) && nodeVariant.hasVariant();
                boolean variantBaseMatch = nodeVariant.hasVariant() && entityVariant.hasVariant()
                        && nodeVariant.baseKey().equals(entityVariant.baseKey());
                if (familyMatch || variantBaseMatch) {
                    score = Math.max(score, 0.72d);
                }
                double bestSimilarity = 0d;
                for (String nodeKey : nodeAliasKeys) {
                    if (nodeKey.isBlank()) {
                        continue;
                    }
                    for (String key : entityKeys) {
                        double similarity = CrossPaperTextNormalizer.similarity(nodeKey, key);
                        if (similarity >= 0.42d) {
                            bestSimilarity = Math.max(bestSimilarity, similarity);
                        }
                        if (isContainedCandidate(nodeKey, key)) {
                            bestSimilarity = Math.max(bestSimilarity, 0.55d);
                        }
                    }
                }
                score = Math.max(score, bestSimilarity);
                // 仅做候选召回，最终是否关联由 AI 语境判定与规则校验决定；不确定时仍不建立关联
                if (score < 0.42d) {
                    continue;
                }
            }
            candidates.add(new Candidate(entity, score, exact));
        }
        candidates.sort(Comparator.comparingDouble(Candidate::score).reversed()
                .thenComparing(item -> item.entity().getId()));
        if (candidates.size() > MAX_CANDIDATES) {
            return new ArrayList<>(candidates.subList(0, MAX_CANDIDATES));
        }
        return candidates;
    }

    private static final Set<String> GENERIC_NAME_KEYS = Set.of(
            "模型", "方法", "算法", "技术", "理论", "概念", "框架", "流程", "数据",
            "检测", "异常", "学习", "网络", "系统", "分析", "评估", "处理");

    /** 知识名称包含关系仅用于候选召回（如缩写/简称被完整名称包含），不直接作为匹配依据 */
    private boolean isContainedCandidate(String left, String right) {
        if (left.isBlank() || right.isBlank()) {
            return false;
        }
        String shorter = left.length() <= right.length() ? left : right;
        String longer = left.length() <= right.length() ? right : left;
        if (shorter.length() < 4 || GENERIC_NAME_KEYS.contains(shorter)) {
            return false;
        }
        return longer.contains(shorter);
    }

    private Set<String> entityKeys(CrossPaperEntity entity) {
        Set<String> keys = new LinkedHashSet<>();
        if (entity.getCanonicalKey() != null && !entity.getCanonicalKey().isBlank()) {
            keys.add(entity.getCanonicalKey());
        }
        for (String alias : parseAliases(entity.getAliasesJson())) {
            String key = CrossPaperTextNormalizer.normalizeKey(alias);
            if (!key.isEmpty()) {
                keys.add(key);
            }
        }
        return keys;
    }

    // ------------------------------------------------------------------ AI 语境判定

    private MatchAiResult callMatchModel(EffectiveModelResolver.ResolvedModel model, NodeContext context,
                                         List<Candidate> candidates, int[] aiCalls) {
        String userPrompt = buildMatchPrompt(context, candidates);
        String systemPrompt = promptTemplates.crossPaperMatch();
        for (int attempt = 1; attempt <= 2; attempt++) {
            try {
                aiCalls[0]++;
                String raw = model.client().complete(systemPrompt, userPrompt);
                Map<String, Object> parsed = parseJsonObject(raw);
                if (parsed == null || !(parsed.get("decisions") instanceof List<?> rawList)) {
                    log.warn("跨论文实体判定第 {} 次输出无法解析 nodeId={} raw={}",
                            attempt, context.node().getId(), CrossPaperTextNormalizer.truncate(raw, 240));
                    continue;
                }
                List<Decision> decisions = new ArrayList<>();
                for (Object item : rawList) {
                    if (item instanceof Map<?, ?> map) {
                        Decision decision = parseDecision(map);
                        if (decision != null) {
                            decisions.add(decision);
                        }
                    }
                }
                String canonicalName = stringValue(parsed.get("canonical_name"));
                List<String> aliases = new ArrayList<>();
                if (parsed.get("aliases") instanceof List<?> aliasList) {
                    for (Object alias : aliasList) {
                        if (alias instanceof String text && !text.isBlank()) {
                            aliases.add(text.trim());
                        }
                    }
                }
                return new MatchAiResult(decisions, canonicalName, aliases);
            } catch (RuntimeException ex) {
                log.warn("跨论文实体判定第 {} 次模型调用失败 nodeId={}: {}",
                        attempt, context.node().getId(), ex.getMessage());
            }
        }
        return null;
    }

    private String buildMatchPrompt(NodeContext context, List<Candidate> candidates) {
        StringBuilder builder = new StringBuilder();
        builder.append("当前节点：\n");
        builder.append("- 论文ID：").append(context.formal().getPaperId()).append('\n');
        builder.append("- 论文标题：").append(safe(context.paperTitle())).append('\n');
        builder.append("- 原始节点ID：").append(context.node().getId()).append('\n');
        builder.append("- 原始名称：").append(safe(context.node().getTitle())).append('\n');
        builder.append("- 规范名称：").append(context.standardized().canonicalName()).append('\n');
        builder.append("- 别名：").append(String.join("、", context.standardized().aliases())).append('\n');
        builder.append("- 知识类型：").append(context.node().getKnowledgeType())
                .append("（类别：").append(context.category()).append("）\n");
        builder.append("- 摘要/定义：").append(safe(context.definition())).append('\n');
        if (!context.evidences().isEmpty()) {
            builder.append("- 原文证据：\n");
            int count = 0;
            for (PaperGraphFormalEvidence evidence : context.evidences()) {
                if (count >= 3) {
                    break;
                }
                builder.append("  * [第").append(evidence.getPageNumber() == null ? "?" : evidence.getPageNumber())
                        .append("页] ")
                        .append(CrossPaperTextNormalizer.truncate(safe(evidence.getEvidenceText()), 260))
                        .append('\n');
                count++;
            }
        }
        builder.append("\n候选共同知识实体（仅可使用下列 entity_id）：\n");
        for (Candidate candidate : candidates) {
            CrossPaperEntity entity = candidate.entity();
            List<CrossPaperMapping> mappings = mappingMapper.selectList(new LambdaQueryWrapper<CrossPaperMapping>()
                    .eq(CrossPaperMapping::getEntityId, entity.getId())
                    .eq(CrossPaperMapping::getDeleted, 0L)
                    .orderByAsc(CrossPaperMapping::getId)
                    .last("LIMIT 3"));
            builder.append("- entity_id=").append(entity.getId())
                    .append(" | 规范名=").append(safe(entity.getCanonicalName()))
                    .append(" | 层级=").append(entity.getEntityLevel())
                    .append(" | 类别=").append(entity.getKnowledgeCategory())
                    .append(" | 类型=").append(safe(entity.getKnowledgeType()))
                    .append(" | 别名=").append(String.join("、", parseAliases(entity.getAliasesJson())));
            if (entity.getParentEntityId() != null) {
                CrossPaperEntity parent = entityMapper.selectById(entity.getParentEntityId());
                if (parent != null && !isDeleted(parent.getDeleted())) {
                    builder.append(" | 上位体系=").append(safe(parent.getCanonicalName()));
                }
            }
            builder.append(" | 定义=").append(CrossPaperTextNormalizer.truncate(safe(entity.getDefinition()), 180));
            if (!mappings.isEmpty()) {
                builder.append(" | 来源：");
                int item = 0;
                for (CrossPaperMapping mapping : mappings) {
                    if (item > 0) {
                        builder.append("；");
                    }
                    builder.append("论文").append(mapping.getPaperId()).append("《")
                            .append(CrossPaperTextNormalizer.truncate(safe(mapping.getNodeTitle()), 60)).append("》");
                    List<PaperGraphFormalEvidence> evs = evidenceForNode(mapping.getFormalId(), mapping.getNodeId());
                    if (!evs.isEmpty()) {
                        builder.append(" 证据[第")
                                .append(evs.get(0).getPageNumber() == null ? "?" : evs.get(0).getPageNumber())
                                .append("页] ")
                                .append(CrossPaperTextNormalizer.truncate(
                                        safe(evs.get(0).getEvidenceText()), 140));
                    }
                    item++;
                }
            }
            builder.append('\n');
        }
        builder.append("\n请按约定输出 JSON 决策。");
        return builder.toString();
    }

    private Decision parseDecision(Map<?, ?> map) {
        Long entityId = longValue(map.get("entity_id") != null ? map.get("entity_id") : map.get("entityId"));
        String relation = stringValue(map.get("relation") != null ? map.get("relation") : map.get("matchType"));
        if (entityId == null || relation == null || relation.isBlank()) {
            return null;
        }
        double confidence = doubleValue(map.get("confidence"));
        String reason = stringValue(map.get("reason"));
        String family = stringValue(map.get("family_name") != null ? map.get("family_name") : map.get("familyName"));
        return new Decision(entityId, relation.trim().toUpperCase(Locale.ROOT), confidence, reason, family);
    }

    // ------------------------------------------------------------------ 辅助

    private List<PaperGraphFormalEvidence> evidenceForNode(Long formalId, Long nodeId) {
        if (formalId == null || nodeId == null) {
            return List.of();
        }
        return formalEvidenceMapper.selectList(new LambdaQueryWrapper<PaperGraphFormalEvidence>()
                .eq(PaperGraphFormalEvidence::getFormalId, formalId)
                .eq(PaperGraphFormalEvidence::getNodeId, nodeId)
                .eq(PaperGraphFormalEvidence::getDeleted, 0L)
                .orderByAsc(PaperGraphFormalEvidence::getPageNumber)
                .orderByAsc(PaperGraphFormalEvidence::getId));
    }

    private String evidenceReference(List<PaperGraphFormalEvidence> evidences) {
        if (evidences == null || evidences.isEmpty()) {
            return null;
        }
        PaperGraphFormalEvidence first = evidences.get(0);
        Map<String, Object> reference = new LinkedHashMap<>();
        reference.put("evidenceId", first.getId());
        reference.put("pageNumber", first.getPageNumber());
        reference.put("evidenceNature", first.getEvidenceNature());
        reference.put("quote", CrossPaperTextNormalizer.truncate(safe(first.getEvidenceText()), 180));
        return JsonUtils.toJson(reference);
    }

    private String definitionOf(PaperGraphFormalNode node) {
        String text = node.getSummary() != null && !node.getSummary().isBlank()
                ? node.getSummary() : node.getContent();
        return CrossPaperTextNormalizer.truncate(text == null ? "" : text, MAX_DEFINITION);
    }

    private String paperTitle(Map<Long, String> cache, Long paperId) {
        if (paperId == null) {
            return "";
        }
        return cache.computeIfAbsent(paperId, id -> {
            Paper paper = paperMapper.selectById(id);
            return paper == null || isDeleted(paper.getDeleted()) ? "" : safe(paper.getTitle());
        });
    }

    private void requirePaperInProject(Long projectId, Long paperId) {
        Long linked = projectPaperMapper.selectCount(new LambdaQueryWrapper<ProjectPaper>()
                .eq(ProjectPaper::getProjectId, projectId)
                .eq(ProjectPaper::getPaperId, paperId)
                .eq(ProjectPaper::getDeleted, 0L));
        if (linked == null || linked == 0) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "该文献不属于当前项目");
        }
    }

    private void updateFailed(Long crossTaskId, Long userId, String message) {
        try {
            crossTaskMapper.update(null, new LambdaUpdateWrapper<CrossPaperTask>()
                    .eq(CrossPaperTask::getId, crossTaskId)
                    .set(CrossPaperTask::getStatus, STATUS_FAILED)
                    .set(CrossPaperTask::getErrorMessage,
                            CrossPaperTextNormalizer.truncate(message == null ? "匹配任务失败" : message, 480))
                    .set(CrossPaperTask::getFinishedAt, LocalDateTime.now())
                    .set(CrossPaperTask::getUpdatedBy, userId));
        } catch (RuntimeException ex) {
            log.warn("更新跨论文任务失败状态异常 crossTaskId={}: {}", crossTaskId, ex.getMessage());
        }
    }

    private List<String> mergeAliases(CrossPaperEntity entity, List<String> incoming) {
        Set<String> merged = new LinkedHashSet<>();
        if (entity.getCanonicalName() != null && !entity.getCanonicalName().isBlank()) {
            // 规范名本身不作为别名重复存
        }
        merged.addAll(parseAliases(entity.getAliasesJson()));
        if (incoming != null) {
            for (String alias : incoming) {
                if (alias != null && !alias.isBlank()) {
                    merged.add(alias.trim());
                }
            }
        }
        String canonicalKey = entity.getCanonicalKey();
        merged.removeIf(alias -> CrossPaperTextNormalizer.normalizeKey(alias).isEmpty()
                || CrossPaperTextNormalizer.normalizeKey(alias).equals(canonicalKey));
        return new ArrayList<>(merged);
    }

    private String aliasJson(List<String> aliases) {
        return JsonUtils.toJson(aliases == null ? List.of() : aliases);
    }

    @SuppressWarnings("unchecked")
    private List<String> parseAliases(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            Object parsed = JsonUtils.fromJson(json, List.class);
            if (parsed instanceof List<?> list) {
                List<String> result = new ArrayList<>();
                for (Object item : list) {
                    if (item instanceof String text && !text.isBlank()) {
                        result.add(text.trim());
                    }
                }
                return result;
            }
        } catch (RuntimeException ignored) {
            // 别名 JSON 损坏时忽略，按无别名处理
        }
        return List.of();
    }

    private Map<String, Object> parseJsonObject(String raw) {
        if (raw == null) {
            return null;
        }
        int start = raw.indexOf('{');
        int end = raw.lastIndexOf('}');
        if (start < 0 || end <= start) {
            return null;
        }
        Object parsed;
        try {
            parsed = JsonUtils.fromJson(raw.substring(start, end + 1), Map.class);
        } catch (RuntimeException ex) {
            return null;
        }
        if (parsed instanceof Map<?, ?> map) {
            Map<String, Object> result = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (entry.getKey() != null) {
                    result.put(String.valueOf(entry.getKey()), entry.getValue());
                }
            }
            return result;
        }
        return null;
    }

    private Long longValue(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value instanceof String text) {
            try {
                return Long.parseLong(text.trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private double doubleValue(Object value) {
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        if (value instanceof String text) {
            try {
                return Double.parseDouble(text.trim());
            } catch (NumberFormatException ignored) {
                return 0d;
            }
        }
        return 0d;
    }

    private String stringValue(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private boolean isDeleted(Long deleted) {
        return deleted != null && deleted != 0L;
    }

    private boolean safeEquals(String left, String right) {
        return left == null ? right == null : left.equals(right);
    }

    private String safe(String value) {
        return value == null ? "" : value;
    }

    private record Candidate(CrossPaperEntity entity, double score, boolean exact) {
    }

    private record Decision(Long entityId, String relation, double confidence, String reason, String familyName) {
    }

    private record MatchAiResult(List<Decision> decisions, String canonicalName, List<String> aliases) {
    }

    private record NodeContext(Long projectId, PaperGraphFormal formal, PaperGraphFormalNode node,
                               String paperTitle, Standardized standardized, String category,
                               String definition, List<PaperGraphFormalEvidence> evidences) {
    }
}
