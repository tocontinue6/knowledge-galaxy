package com.researchos.graph;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.researchos.audit.AuditService;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.common.util.JsonUtils;
import com.researchos.graph.mapper.KnowledgeRelationMapper;
import com.researchos.knowledge.KnowledgeDedup;
import com.researchos.knowledge.KnowledgeExtractionService;
import com.researchos.knowledge.KnowledgeItem;
import com.researchos.knowledge.KnowledgeSource;
import com.researchos.knowledge.mapper.KnowledgeItemMapper;
import com.researchos.knowledge.mapper.KnowledgeSourceMapper;
import com.researchos.literature.Paper;
import com.researchos.literature.PaperChunk;
import com.researchos.literature.PaperService;
import com.researchos.literature.ProjectPaper;
import com.researchos.literature.mapper.PaperChunkMapper;
import com.researchos.literature.mapper.ProjectPaperMapper;
import com.researchos.model.ModelClient;
import com.researchos.model.PromptTemplates;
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
import java.util.ArrayList;
import java.util.Collection;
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
 * 项目知识图谱草稿：AI 抽取后直接生成候选节点与候选关系。
 * 流程按 EXTRACTING → DEDUPING → RELATING → COMPLETED 分阶段执行，
 * 阶段结果落库；失败重试时从未完成阶段继续，不重复抽取、不重复建边。
 */
@Service
public class KnowledgeGraphDraftService {

    private static final Logger log = LoggerFactory.getLogger(KnowledgeGraphDraftService.class);

    public static final String STAGE_EXTRACTING = "EXTRACTING";
    public static final String STAGE_DEDUPING = "DEDUPING";
    public static final String STAGE_RELATING = "RELATING";
    public static final String STAGE_COMPLETED = "COMPLETED";

    private static final int POOL_LIMIT = 500;
    private static final int CONTENT_PREVIEW = 320;
    private static final int RELATION_PREVIEW = 200;
    private static final int MAX_DEDUP_CANDIDATES = 2;
    private static final int MAX_DEDUP_PAIRS = 30;
    private static final int DEDUP_BATCH_SIZE = 15;
    private static final int SUGGEST_APPROVED_LIMIT = 40;
    private static final int MAX_RELATIONS = 12;
    private static final int MIN_EVIDENCE_LENGTH = 12;
    private static final BigDecimal MIN_CONFIDENCE = BigDecimal.valueOf(0.6);
    private static final BigDecimal MIN_INFERRED_CONFIDENCE = BigDecimal.valueOf(0.75);

    private static final double TITLE_CANDIDATE = 0.65;
    private static final double CONTENT_CANDIDATE = 0.60;
    private static final double TITLE_WITH_CONTENT = 0.40;
    private static final double AUTO_CONFIRM_CONTENT = 0.95;
    private static final double AUTO_CONFIRM_TITLE_CONTENT = 0.92;
    private static final double FALLBACK_CONTENT = 0.70;

    private static final Set<String> AI_RELATION_TYPES = Set.of(
            "PREREQUISITE", "EXTENDS", "SUPPORTS", "CONTRASTS", "CAUSES", "APPLIES_TO", "PART_OF");
    private static final Set<String> JUDGMENT_TYPES = Set.of("EXPLICIT", "INFERRED");

    private final ProjectAccessGuard accessGuard;
    private final PaperService paperService;
    private final ProjectPaperMapper projectPaperMapper;
    private final PaperChunkMapper paperChunkMapper;
    private final KnowledgeItemMapper itemMapper;
    private final KnowledgeSourceMapper sourceMapper;
    private final KnowledgeRelationMapper relationMapper;
    private final KnowledgeExtractionService extractionService;
    private final ModelClient modelClient;
    private final PromptTemplates promptTemplates;
    private final QuotaService quotaService;
    private final AuditService auditService;
    private final TaskService taskService;
    private final TransactionTemplate transactionTemplate;

    public KnowledgeGraphDraftService(ProjectAccessGuard accessGuard, PaperService paperService,
                                      ProjectPaperMapper projectPaperMapper,
                                      PaperChunkMapper paperChunkMapper,
                                      KnowledgeItemMapper itemMapper,
                                      KnowledgeSourceMapper sourceMapper,
                                      KnowledgeRelationMapper relationMapper,
                                      KnowledgeExtractionService extractionService,
                                      ModelClient modelClient, PromptTemplates promptTemplates,
                                      QuotaService quotaService, AuditService auditService,
                                      TaskService taskService,
                                      PlatformTransactionManager transactionManager) {
        this.accessGuard = accessGuard;
        this.paperService = paperService;
        this.projectPaperMapper = projectPaperMapper;
        this.paperChunkMapper = paperChunkMapper;
        this.itemMapper = itemMapper;
        this.sourceMapper = sourceMapper;
        this.relationMapper = relationMapper;
        this.extractionService = extractionService;
        this.modelClient = modelClient;
        this.promptTemplates = promptTemplates;
        this.quotaService = quotaService;
        this.auditService = auditService;
        this.taskService = taskService;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    /**
     * 发起图谱草稿任务。文献必须已解析且属于当前项目；同项目同论文的进行中任务直接复用。
     */
    public TaskRecord requestDraft(Long projectId, Long paperId, Long userId, String roleCode) {
        accessGuard.require(projectId, userId, roleCode);
        Paper paper = paperService.requireAccessible(paperId, userId, roleCode);
        if (!"COMPLETED".equals(paper.getParseStatus())) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "文献尚未解析完成，暂不能生成知识图谱草稿");
        }
        Long linked = projectPaperMapper.selectCount(new LambdaQueryWrapper<ProjectPaper>()
                .eq(ProjectPaper::getProjectId, projectId)
                .eq(ProjectPaper::getPaperId, paperId)
                .eq(ProjectPaper::getDeleted, 0L));
        if (linked == null || linked == 0) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "该文献不属于当前项目");
        }
        return taskService.createKnowledgeGraphTask(projectId, userId, paperId);
    }

    /**
     * 自动触发：论文解析完成或关联到项目后，为该项目创建图谱草稿任务。
     * 自动触发失败只记录日志，不影响解析/关联主流程；重复触发由任务幂等去重。
     */
    public void triggerForProject(Long projectId, Long paperId, Long userId) {
        if (projectId == null || paperId == null || userId == null) {
            return;
        }
        try {
            TaskRecord task = taskService.createKnowledgeGraphTask(projectId, userId, paperId);
            log.info("自动触发图谱草稿 taskId={} projectId={} paperId={}", task.getId(), projectId, paperId);
        } catch (RuntimeException ex) {
            log.warn("自动触发图谱草稿失败 projectId={} paperId={}: {}", projectId, paperId, ex.getMessage());
        }
    }

    /**
     * 任务执行入口：阶段可重复进入，已完成阶段不会重复执行。
     */
    public void execute(TaskRecord task) {
        Long projectId = task.getProjectId();
        Long paperId = task.getBusinessId();
        Long userId = task.getUserId() == null ? task.getCreatedBy() : task.getUserId();
        if (projectId == null || paperId == null) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "图谱草稿任务缺少项目或文献");
        }

        List<Long> knowledgeIds = readKnowledgeIds(task.getOutputData());
        if (knowledgeIds.isEmpty()) {
            knowledgeIds = extractionService.existingKnowledgeIds(projectId, paperId);
        }
        String stage = task.getCurrentStage();
        if (knowledgeIds.isEmpty()) {
            KnowledgeExtractionService.ExtractionResult result =
                    extractionService.extractForTaskResult(projectId, paperId, userId,
                            task.getModelProfileId());
            knowledgeIds = result.knowledgeIds();
            stage = STAGE_EXTRACTING;
            taskService.saveOutputData(task.getId(), JsonUtils.toJson(Map.of("knowledgeIds", knowledgeIds)));
            taskService.updateStage(task.getId(), stage, 40);
            log.info("图谱草稿抽取完成 taskId={} paperId={} created={}", task.getId(), paperId,
                    result.createdCount());
        } else if (stage == null) {
            // 该论文在本项目已有知识节点：复用节点，不重复调用抽取模型
            stage = STAGE_EXTRACTING;
            taskService.saveOutputData(task.getId(), JsonUtils.toJson(Map.of("knowledgeIds", knowledgeIds)));
            taskService.updateStage(task.getId(), stage, 40);
        }

        int[] dedupStats = new int[]{0, 0};
        if (STAGE_EXTRACTING.equals(stage)) {
            dedupStats = dedupe(projectId, knowledgeIds, userId);
            stage = STAGE_DEDUPING;
            taskService.updateStage(task.getId(), stage, 70);
        }

        int createdRelations = 0;
        if (STAGE_DEDUPING.equals(stage)) {
            createdRelations = relate(projectId, paperId, knowledgeIds, userId);
            stage = STAGE_RELATING;
            taskService.updateStage(task.getId(), stage, 92);
        }

        taskService.updateStage(task.getId(), STAGE_COMPLETED, 100);
        taskService.markCompleted(task.getId(), 100);
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("paperId", paperId);
        detail.put("knowledgeCount", knowledgeIds.size());
        detail.put("possibleDuplicates", dedupStats[0]);
        detail.put("confirmedDuplicates", dedupStats[1]);
        detail.put("createdRelations", createdRelations);
        auditService.record(userId, "KNOWLEDGE_GRAPH_DRAFT", "PROJECT", projectId, detail);
        log.info("图谱草稿任务完成 taskId={} paperId={} nodes={} relations={}", task.getId(), paperId,
                knowledgeIds.size(), createdRelations);
    }

    // ------------------------------------------------------------------ 去重

    /**
     * 三级去重：标题归一化预筛 → 内容相似度 → 模型判定。
     * 无法确认时保留独立节点并标记 POSSIBLE_DUP，绝不自动合并。
     *
     * @return [疑似重复数, 确认重复数]
     */
    public int[] dedupe(Long projectId, List<Long> newIds, Long userId) {
        List<KnowledgeItem> loaded = loadItems(projectId, newIds);
        List<KnowledgeItem> newItems = loaded.stream()
                .filter(item -> !"REJECTED".equals(item.getReviewStatus()))
                .toList();
        if (newItems.isEmpty()) {
            return new int[]{0, 0};
        }
        List<KnowledgeItem> existing = itemMapper.selectList(new LambdaQueryWrapper<KnowledgeItem>()
                .eq(KnowledgeItem::getProjectId, projectId)
                .eq(KnowledgeItem::getDeleted, 0L)
                .ne(KnowledgeItem::getReviewStatus, "REJECTED")
                .notIn(KnowledgeItem::getId, newIds)
                .orderByDesc(KnowledgeItem::getId)
                .last("LIMIT " + POOL_LIMIT));

        List<NodeProfile> pool = new ArrayList<>();
        existing.forEach(item -> pool.add(new NodeProfile(item)));

        Map<Long, List<Candidate>> candidatesByItem = new LinkedHashMap<>();
        Map<Long, Candidate> autoConfirmed = new LinkedHashMap<>();
        List<Pair> pairs = new ArrayList<>();
        Set<Long> newIdSet = new HashSet<>(newIds);
        for (KnowledgeItem item : newItems) {
            NodeProfile self = new NodeProfile(item);
            List<Candidate> candidates = findCandidates(self, pool);
            candidatesByItem.put(item.getId(), candidates);
            if (!candidates.isEmpty()) {
                Candidate top = candidates.get(0);
                boolean autoConfirm = (top.exactTitle() && top.contentSimilarity() >= AUTO_CONFIRM_TITLE_CONTENT)
                        || top.contentSimilarity() >= AUTO_CONFIRM_CONTENT;
                if (autoConfirm) {
                    autoConfirmed.put(item.getId(), top);
                } else {
                    for (Candidate candidate : candidates) {
                        if (pairs.size() >= MAX_DEDUP_PAIRS) {
                            break;
                        }
                        pairs.add(new Pair(item, candidate));
                    }
                }
            }
            // 本轮节点加入池中，后续节点可与前面的新节点比对
            pool.add(self);
        }

        Map<String, String> decisions = judgeDuplicates(pairs);
        Map<Long, DedupResult> results = new LinkedHashMap<>();
        for (KnowledgeItem item : newItems) {
            Candidate auto = autoConfirmed.get(item.getId());
            if (auto != null) {
                results.put(item.getId(), new DedupResult("CONFIRMED_DUP", auto.item().getId()));
                continue;
            }
            results.put(item.getId(), decide(item, candidatesByItem.get(item.getId()), decisions));
        }

        Map<Long, Long> chain = new HashMap<>();
        existing.forEach(item -> {
            if (item.getDuplicateOfId() != null) {
                chain.put(item.getId(), item.getDuplicateOfId());
            }
        });
        results.forEach((newId, result) -> {
            if (result.duplicateOfId() != null) {
                chain.put(newId, result.duplicateOfId());
            }
        });

        int possible = 0;
        int confirmed = 0;
        List<DedupUpdate> updates = new ArrayList<>();
        for (KnowledgeItem item : newItems) {
            DedupResult result = results.get(item.getId());
            Long canonical = resolveCanonical(result.duplicateOfId(), chain);
            if (canonical != null && (canonical.equals(item.getId())
                    || (!newIdSet.contains(canonical) && !containsItem(existing, canonical)))) {
                canonical = null;
            }
            String status = result.status();
            if (canonical == null) {
                status = "UNIQUE";
            }
            if ("POSSIBLE_DUP".equals(status)) {
                possible++;
            } else if ("CONFIRMED_DUP".equals(status)) {
                confirmed++;
            }
            updates.add(new DedupUpdate(item.getId(), item.getTitle(), status, canonical));
        }
        transactionTemplate.execute(tx -> {
            for (DedupUpdate update : updates) {
                itemMapper.update(null, new LambdaUpdateWrapper<KnowledgeItem>()
                        .eq(KnowledgeItem::getId, update.itemId())
                        .eq(KnowledgeItem::getProjectId, projectId)
                        .set(KnowledgeItem::getDedupKey, KnowledgeDedup.key(update.title()))
                        .set(KnowledgeItem::getDedupStatus, update.status())
                        .set(KnowledgeItem::getDuplicateOfId, update.duplicateOfId()));
            }
            return null;
        });
        log.info("知识去重完成 projectId={} nodes={} possible={} confirmed={}",
                projectId, newItems.size(), possible, confirmed);
        return new int[]{possible, confirmed};
    }

    private DedupResult decide(KnowledgeItem item, List<Candidate> candidates,
                               Map<String, String> decisions) {
        if (candidates == null || candidates.isEmpty()) {
            return new DedupResult("UNIQUE", null);
        }
        Candidate top = candidates.get(0);
        if (decisions.isEmpty()) {
            return fallback(item, top);
        }
        boolean judgedAll = true;
        boolean uncertain = false;
        for (Candidate candidate : candidates) {
            String decision = decisions.get(pairKey(item.getId(), candidate.item().getId()));
            if (decision == null) {
                judgedAll = false;
                continue;
            }
            if ("DUPLICATE".equals(decision)) {
                return new DedupResult("CONFIRMED_DUP", candidate.item().getId());
            }
            if ("UNCERTAIN".equals(decision)) {
                uncertain = true;
            }
        }
        if (uncertain) {
            return new DedupResult("POSSIBLE_DUP", top.item().getId());
        }
        if (judgedAll) {
            return new DedupResult("UNIQUE", null);
        }
        return fallback(item, top);
    }

    private DedupResult fallback(KnowledgeItem item, Candidate top) {
        boolean strong = top.exactTitle() || top.titleSimilarity() >= TITLE_CANDIDATE
                || top.contentSimilarity() >= FALLBACK_CONTENT;
        return strong ? new DedupResult("POSSIBLE_DUP", top.item().getId())
                : new DedupResult("UNIQUE", null);
    }

    private List<Candidate> findCandidates(NodeProfile self, List<NodeProfile> pool) {
        List<Candidate> candidates = new ArrayList<>();
        for (NodeProfile other : pool) {
            if (Objects.equals(self.item().getId(), other.item().getId())) {
                continue;
            }
            boolean exactTitle = !self.normalizedTitle().isEmpty()
                    && self.normalizedTitle().equals(other.normalizedTitle());
            double titleSimilarity = exactTitle ? 1d
                    : KnowledgeDedup.similarity(self.titleGrams(), other.titleGrams());
            double contentSimilarity = KnowledgeDedup.similarity(self.contentGrams(), other.contentGrams());
            boolean hit = exactTitle
                    || contentSimilarity >= CONTENT_CANDIDATE
                    || (titleSimilarity >= TITLE_CANDIDATE && contentSimilarity >= TITLE_WITH_CONTENT);
            if (hit) {
                candidates.add(new Candidate(other.item(), titleSimilarity, contentSimilarity, exactTitle));
            }
        }
        candidates.sort((left, right) -> {
            if (left.exactTitle() != right.exactTitle()) {
                return left.exactTitle() ? -1 : 1;
            }
            return Double.compare(score(right), score(left));
        });
        return candidates.size() > MAX_DEDUP_CANDIDATES
                ? candidates.subList(0, MAX_DEDUP_CANDIDATES) : candidates;
    }

    private double score(Candidate candidate) {
        return Math.max(candidate.titleSimilarity(), candidate.contentSimilarity());
    }

    private Map<String, String> judgeDuplicates(List<Pair> pairs) {
        Map<String, String> decisions = new HashMap<>();
        if (pairs.isEmpty()) {
            return decisions;
        }
        for (int start = 0; start < pairs.size(); start += DEDUP_BATCH_SIZE) {
            List<Pair> batch = pairs.subList(start, Math.min(start + DEDUP_BATCH_SIZE, pairs.size()));
            String prompt = buildDedupPrompt(batch);
            String raw;
            try {
                raw = modelClient.complete(promptTemplates.dedup(), prompt);
            } catch (RuntimeException ex) {
                log.warn("去重判定模型调用失败，保留独立节点待人工确认：{}", ex.getMessage());
                return decisions;
            }
            int before = decisions.size();
            Set<String> validKeys = new HashSet<>();
            batch.forEach(pair -> validKeys.add(pairKey(pair.newItem().getId(), pair.candidate().item().getId())));
            for (Map<String, Object> node : parseDecisions(raw)) {
                Long newId = toLong(node.get("newId"));
                Long candidateId = toLong(node.get("candidateId"));
                String decision = stringValue(node.get("decision"));
                if (newId == null || candidateId == null || decision == null) {
                    continue;
                }
                String key = pairKey(newId, candidateId);
                String upper = decision.toUpperCase(Locale.ROOT);
                if (validKeys.contains(key)
                        && Set.of("DUPLICATE", "DISTINCT", "UNCERTAIN").contains(upper)) {
                    decisions.put(key, upper);
                }
            }
            log.info("去重判定完成 batchPairs={} parsedDecisions={}", batch.size(), decisions.size() - before);
        }
        return decisions;
    }

    private String buildDedupPrompt(List<Pair> pairs) {
        StringBuilder builder = new StringBuilder("待判定 pair（只判定下列组合）：\n");
        int index = 1;
        for (Pair pair : pairs) {
            builder.append("[PAIR ").append(index++).append("]\n");
            appendDedupLine(builder, "NEW", pair.newItem());
            appendDedupLine(builder, "CANDIDATE", pair.candidate().item());
        }
        return builder.toString();
    }

    private void appendDedupLine(StringBuilder builder, String label, KnowledgeItem item) {
        builder.append(label)
                .append(" id=").append(item.getId())
                .append(" | 类型=").append(safe(item.getKnowledgeType()))
                .append(" | 标题=").append(safe(item.getTitle()))
                .append(" | 内容=").append(truncate(safe(item.getContent()).replaceAll("\\s+", " "),
                        CONTENT_PREVIEW))
                .append('\n');
    }

    // ------------------------------------------------------------------ 关系生成

    /**
     * 关系生成：节点池 = 本轮新节点 + 项目已审核节点。
     * 每条边必须有来源论文、原文证据与页码/原文块定位，证据必须能在原文块中匹配到。
     */
    public int relate(Long projectId, Long paperId, List<Long> newIds, Long userId) {
        Map<Long, KnowledgeItem> pool = new LinkedHashMap<>();
        loadItems(projectId, newIds).forEach(item -> {
            if (!"REJECTED".equals(item.getReviewStatus())) {
                pool.put(item.getId(), item);
            }
        });
        Set<Long> newIdSet = new HashSet<>(pool.keySet());
        itemMapper.selectList(new LambdaQueryWrapper<KnowledgeItem>()
                        .eq(KnowledgeItem::getProjectId, projectId)
                        .eq(KnowledgeItem::getDeleted, 0L)
                        .eq(KnowledgeItem::getReviewStatus, "APPROVED")
                        .notIn(KnowledgeItem::getId, newIds)
                        .orderByDesc(KnowledgeItem::getId)
                        .last("LIMIT " + SUGGEST_APPROVED_LIMIT))
                .forEach(item -> pool.put(item.getId(), item));
        if (pool.size() < 2) {
            return 0;
        }

        Map<Long, List<KnowledgeSource>> sourcesByKnowledge = loadSources(pool.keySet());
        String userPrompt = buildRelationsPrompt(pool.values(), sourcesByKnowledge, paperId);
        String raw;
        try {
            raw = modelClient.complete(promptTemplates.relations(), userPrompt);
        } catch (RuntimeException ex) {
            throw new BusinessException(ResultCode.MODEL_CALL_FAILED, "关系生成失败，请稍后重试");
        }
        List<Map<String, Object>> candidates = parseRelations(raw);

        Set<Long> projectPaperIds = projectPaperIds(projectId);
        Set<String> knownKeys = new LinkedHashSet<>();
        relationMapper.selectList(new LambdaQueryWrapper<KnowledgeRelation>()
                        .eq(KnowledgeRelation::getProjectId, projectId)
                        .eq(KnowledgeRelation::getDeleted, 0L))
                .forEach(relation -> knownKeys.add(key(relation.getSourceKnowledgeId(),
                        relation.getTargetKnowledgeId(), relation.getRelationType(),
                        relation.getPaperId())));
        Map<Long, List<PaperChunk>> chunkCache = new HashMap<>();
        List<KnowledgeRelation> relations = new ArrayList<>();
        candidates.sort((left, right) -> Double.compare(confidenceValue(right), confidenceValue(left)));
        for (Map<String, Object> node : candidates) {
            if (relations.size() >= MAX_RELATIONS) {
                break;
            }
            Long sourceId = toLong(node.get("sourceId"));
            Long targetId = toLong(node.get("targetId"));
            if (sourceId == null || targetId == null || sourceId.equals(targetId)
                    || !pool.containsKey(sourceId) || !pool.containsKey(targetId)) {
                continue;
            }
            // 草稿关系至少一端是本轮新节点，避免重复生成已有节点之间的旧关系
            if (!newIdSet.contains(sourceId) && !newIdSet.contains(targetId)) {
                continue;
            }
            String relationType = normalizeRelationType(stringValue(node.get("relationType")));
            String description = truncate(stringValue(node.get("description")), 1000);
            if (relationType == null || description == null) {
                continue;
            }
            String judgmentType = normalizeJudgmentType(stringValue(node.get("evidenceType")));
            BigDecimal confidence = toConfidence(node.get("confidence"));
            if (judgmentType == null || confidence == null
                    || confidence.compareTo(MIN_CONFIDENCE) < 0) {
                continue;
            }
            if ("INFERRED".equals(judgmentType) && confidence.compareTo(MIN_INFERRED_CONFIDENCE) < 0) {
                continue;
            }
            Long sourcePaperId = toLong(node.get("sourcePaperId"));
            if (sourcePaperId == null || !projectPaperIds.contains(sourcePaperId)) {
                continue;
            }
            String evidenceText = truncate(stringValue(node.get("evidenceText")), 2000);
            if (evidenceText == null) {
                continue;
            }
            EvidenceMatch match = matchEvidence(sourcePaperId, evidenceText, chunkCache);
            if (match == null) {
                continue;
            }
            String relationKey = key(sourceId, targetId, relationType, sourcePaperId);
            if (!knownKeys.add(relationKey)) {
                continue;
            }
            KnowledgeRelation relation = new KnowledgeRelation();
            relation.setProjectId(projectId);
            relation.setSourceKnowledgeId(sourceId);
            relation.setTargetKnowledgeId(targetId);
            relation.setRelationType(relationType);
            relation.setDescription(description);
            relation.setSourceType("AI_DRAFT");
            relation.setReviewStatus("PENDING");
            relation.setConfidence(confidence);
            relation.setPaperId(sourcePaperId);
            relation.setEvidenceText(evidenceText);
            relation.setEvidencePage(match.pageNumber());
            relation.setEvidenceChunkId(match.chunkId());
            relation.setJudgmentType(judgmentType);
            relation.setCreatedBy(userId);
            relation.setUpdatedBy(userId);
            relations.add(relation);
        }

        transactionTemplate.execute(tx -> {
            quotaService.consume(userId, "KNOWLEDGE_GRAPH_DRAFT", 1, "AI 生成知识图谱草稿");
            relations.forEach(relationMapper::insert);
            return null;
        });
        log.info("图谱草稿关系生成完成 projectId={} paperId={} candidates={} created={}",
                projectId, paperId, candidates.size(), relations.size());
        return relations.size();
    }

    private String buildRelationsPrompt(Collection<KnowledgeItem> items,
                                        Map<Long, List<KnowledgeSource>> sourcesByKnowledge,
                                        Long paperId) {
        StringBuilder builder = new StringBuilder("项目知识节点清单（只能使用下列 ID）：\n");
        builder.append("本轮新论文 ID=").append(paperId)
                .append("，状态为「待审核」的节点来自本轮新抽取。\n");
        for (KnowledgeItem item : items) {
            builder.append("ID=").append(item.getId())
                    .append(" | 状态=").append("APPROVED".equals(item.getReviewStatus()) ? "已审核" : "待审核")
                    .append(" | 类型=").append(safe(item.getKnowledgeType()))
                    .append(" | 标题=").append(safe(item.getTitle()))
                    .append(" | 内容=").append(truncate(safe(item.getContent()).replaceAll("\\s+", " "),
                            RELATION_PREVIEW));
            List<KnowledgeSource> sources = sourcesByKnowledge.getOrDefault(item.getId(), List.of());
            List<String> paperIds = sources.stream().map(KnowledgeSource::getPaperId)
                    .filter(Objects::nonNull).distinct().limit(3).map(String::valueOf).toList();
            if (!paperIds.isEmpty()) {
                builder.append(" | 来源论文=").append(String.join(",", paperIds));
            }
            KnowledgeSource evidence = sources.stream()
                    .filter(source -> source.getEvidenceText() != null && !source.getEvidenceText().isBlank())
                    .findFirst().orElse(null);
            if (evidence != null) {
                builder.append(" | 页码=").append(evidence.getPageNumber() == null ? "" : evidence.getPageNumber())
                        .append(" | 证据=").append(truncate(evidence.getEvidenceText().replaceAll("\\s+", " "), 120));
            }
            builder.append('\n');
        }
        return builder.toString();
    }

    /**
     * 证据校验：证据文本必须能在来源论文的原文块中找到；页码以命中块为准。
     */
    private EvidenceMatch matchEvidence(Long paperId, String evidenceText,
                                        Map<Long, List<PaperChunk>> cache) {
        String normalizedEvidence = normalizeEvidence(evidenceText);
        if (normalizedEvidence.length() < MIN_EVIDENCE_LENGTH) {
            return null;
        }
        List<PaperChunk> chunks = cache.computeIfAbsent(paperId, id ->
                paperChunkMapper.selectList(new LambdaQueryWrapper<PaperChunk>()
                        .eq(PaperChunk::getPaperId, id)
                        .eq(PaperChunk::getDeleted, 0L)
                        .orderByAsc(PaperChunk::getChunkIndex)));
        for (PaperChunk chunk : chunks) {
            String normalizedChunk = normalizeEvidence(chunk.getChunkText());
            if (normalizedChunk.contains(normalizedEvidence)) {
                return new EvidenceMatch(chunk.getId(), chunk.getPageNumber());
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ 通用

    private List<KnowledgeItem> loadItems(Long projectId, Collection<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        return itemMapper.selectList(new LambdaQueryWrapper<KnowledgeItem>()
                .eq(KnowledgeItem::getProjectId, projectId)
                .eq(KnowledgeItem::getDeleted, 0L)
                .in(KnowledgeItem::getId, ids)
                .orderByAsc(KnowledgeItem::getId));
    }

    private Map<Long, List<KnowledgeSource>> loadSources(Set<Long> knowledgeIds) {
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

    private List<Long> readKnowledgeIds(String outputData) {
        if (outputData == null || outputData.isBlank()) {
            return List.of();
        }
        Map<?, ?> parsed = JsonUtils.fromJson(outputData, Map.class);
        if (parsed == null || !(parsed.get("knowledgeIds") instanceof List<?> list)) {
            return List.of();
        }
        List<Long> ids = new ArrayList<>();
        for (Object element : list) {
            Long id = toLong(element);
            if (id != null) {
                ids.add(id);
            }
        }
        return ids;
    }

    private List<Map<String, Object>> parseDecisions(String raw) {
        Map<?, ?> parsed = parseJsonObject(raw);
        if (parsed == null || !(parsed.get("decisions") instanceof List<?> list)) {
            return List.of();
        }
        return mapsOf(list);
    }

    private List<Map<String, Object>> parseRelations(String raw) {
        Map<?, ?> parsed = parseJsonObject(raw);
        if (parsed == null || !(parsed.get("relations") instanceof List<?> list)) {
            return List.of();
        }
        return mapsOf(list);
    }

    private Map<?, ?> parseJsonObject(String raw) {
        if (raw == null) {
            return null;
        }
        int start = raw.indexOf('{');
        int end = raw.lastIndexOf('}');
        if (start < 0 || end <= start) {
            return null;
        }
        return JsonUtils.fromJson(raw.substring(start, end + 1), Map.class);
    }

    private List<Map<String, Object>> mapsOf(List<?> list) {
        List<Map<String, Object>> result = new ArrayList<>();
        for (Object element : list) {
            if (element instanceof Map<?, ?> map) {
                @SuppressWarnings("unchecked")
                Map<String, Object> typed = (Map<String, Object>) map;
                result.add(typed);
            }
        }
        return result;
    }

    private boolean containsItem(List<KnowledgeItem> items, Long id) {
        return items.stream().anyMatch(item -> Objects.equals(item.getId(), id));
    }

    private Long resolveCanonical(Long duplicateOfId, Map<Long, Long> chain) {
        Long current = duplicateOfId;
        int guard = 0;
        while (current != null && guard++ < 8) {
            Long next = chain.get(current);
            if (next == null || next.equals(current)) {
                break;
            }
            current = next;
        }
        return current;
    }

    private String pairKey(Long newId, Long candidateId) {
        return newId + ":" + candidateId;
    }

    private String key(Long sourceId, Long targetId, String relationType, Long paperId) {
        return sourceId + ":" + targetId + ":" + relationType + ":" + (paperId == null ? 0 : paperId);
    }

    private String normalizeRelationType(String type) {
        if (type == null) {
            return null;
        }
        String upper = type.trim().toUpperCase(Locale.ROOT);
        return AI_RELATION_TYPES.contains(upper) ? upper : null;
    }

    private String normalizeJudgmentType(String type) {
        if (type == null) {
            return null;
        }
        String upper = type.trim().toUpperCase(Locale.ROOT);
        return JUDGMENT_TYPES.contains(upper) ? upper : null;
    }

    private String normalizeEvidence(String text) {
        if (text == null) {
            return "";
        }
        String lower = text.toLowerCase(Locale.ROOT);
        StringBuilder builder = new StringBuilder(lower.length());
        for (int i = 0; i < lower.length(); i++) {
            char ch = lower.charAt(i);
            if (Character.isLetterOrDigit(ch)) {
                builder.append(ch);
            }
        }
        return builder.toString();
    }

    private BigDecimal toConfidence(Object value) {
        if (value instanceof Number number) {
            double raw = Math.max(0d, Math.min(1d, number.doubleValue()));
            return BigDecimal.valueOf(raw).setScale(3, RoundingMode.HALF_UP);
        }
        return null;
    }

    private double confidenceValue(Map<String, Object> node) {
        Object value = node == null ? null : node.get("confidence");
        return value instanceof Number number ? number.doubleValue() : 0d;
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

    private String stringValue(Object value) {
        if (value == null) {
            return null;
        }
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? null : text;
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

    private record NodeProfile(KnowledgeItem item, String normalizedTitle,
                               Set<String> titleGrams, Set<String> contentGrams) {
        NodeProfile(KnowledgeItem item) {
            this(item, KnowledgeDedup.normalize(item.getTitle()),
                    KnowledgeDedup.bigrams(item.getTitle()),
                    KnowledgeDedup.bigrams(item.getContent()));
        }
    }

    private record Candidate(KnowledgeItem item, double titleSimilarity,
                             double contentSimilarity, boolean exactTitle) {
    }

    private record Pair(KnowledgeItem newItem, Candidate candidate) {
    }

    private record DedupResult(String status, Long duplicateOfId) {
    }

    private record DedupUpdate(Long itemId, String title, String status, Long duplicateOfId) {
    }

    private record EvidenceMatch(Long chunkId, Integer pageNumber) {
    }
}
