package com.researchos.reference.candidate;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.researchos.audit.AuditService;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.common.util.JsonUtils;
import com.researchos.literature.Paper;
import com.researchos.literature.PaperService;
import com.researchos.literature.PaperSummary;
import com.researchos.literature.mapper.PaperMapper;
import com.researchos.literature.mapper.PaperSummaryMapper;
import com.researchos.model.EffectiveModelResolver;
import com.researchos.model.PromptTemplates;
import com.researchos.observability.ModelCallContext;
import com.researchos.papergraph.mainline.PaperMainline;
import com.researchos.papergraph.mainline.PaperMainlineNode;
import com.researchos.papergraph.mainline.mapper.PaperMainlineMapper;
import com.researchos.papergraph.mainline.mapper.PaperMainlineNodeMapper;
import com.researchos.quota.QuotaService;
import com.researchos.reference.ReferencePaper;
import com.researchos.reference.mapper.ReferencePaperMapper;
import com.researchos.reference.search.AcademicSearchProperties;
import com.researchos.task.TaskRecord;
import com.researchos.task.TaskService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 论文关联候选 AI 精筛（第 1 步）：
 * 结合核心论文元数据、结构化摘要摘要与研究主线节点，对向前追溯参考文献与向后追踪被引文献
 * 分别输出研究内容相关性、研究方法相关性、相关性类型、年份/经典价值与推荐理由。
 *
 * AI 调用完全复用统一模型解析（EffectiveModelResolver）+ 统一埋点客户端 + 额度与审计，
 * 结果写入候选记录并保留模型与原始判断快照。
 */
@Service
public class CandidateScreeningService {

    private static final Logger log = LoggerFactory.getLogger(CandidateScreeningService.class);

    public static final String TASK_TYPE = "CANDIDATE_SCREENING";
    private static final String BUSINESS_TYPE = "CANDIDATE_SCREENING";
    private static final String SUMMARY_TYPE_STRUCTURED = "STRUCTURED";
    private static final String SUMMARY_STATUS_COMPLETED = "COMPLETED";
    private static final int MAX_REASON_CHARS = 2000;
    private static final int MAX_FIELD_CHARS = 800;
    private static final int BATCH_SIZE = 8;

    private static final Set<String> RELEVANCE_TYPES = Set.of("BOTH", "CONTENT", "METHOD", "GENERAL");
    private static final Set<String> CONFIDENCES = Set.of("HIGH", "MEDIUM", "LOW");
    private static final Set<String> YEAR_VALUES = Set.of("CLASSIC", "RECENT", "NORMAL");
    private static final Set<String> CONNECTION_TYPES = Set.of("A", "B", "C", "D", "NONE");
    private static final Set<String> VERIFICATION_STATUSES = Set.of("CONFIRMED", "PENDING_VERIFY", "NOT_VERIFIED");

    private final PaperService paperService;
    private final PaperMapper paperMapper;
    private final PaperSummaryMapper paperSummaryMapper;
    private final ReferencePaperMapper referencePaperMapper;
    private final PaperMainlineMapper paperMainlineMapper;
    private final PaperMainlineNodeMapper paperMainlineNodeMapper;
    private final TaskService taskService;
    private final EffectiveModelResolver modelResolver;
    private final PromptTemplates promptTemplates;
    private final QuotaService quotaService;
    private final AuditService auditService;
    private final KnowledgeAnchorService anchorService;
    private final AcademicSearchProperties properties;

    public CandidateScreeningService(PaperService paperService, PaperMapper paperMapper,
                                     PaperSummaryMapper paperSummaryMapper,
                                     ReferencePaperMapper referencePaperMapper,
                                     PaperMainlineMapper paperMainlineMapper,
                                     PaperMainlineNodeMapper paperMainlineNodeMapper,
                                     TaskService taskService, EffectiveModelResolver modelResolver,
                                     PromptTemplates promptTemplates, QuotaService quotaService,
                                     AuditService auditService, KnowledgeAnchorService anchorService,
                                     AcademicSearchProperties properties) {
        this.paperService = paperService;
        this.paperMapper = paperMapper;
        this.paperSummaryMapper = paperSummaryMapper;
        this.referencePaperMapper = referencePaperMapper;
        this.paperMainlineMapper = paperMainlineMapper;
        this.paperMainlineNodeMapper = paperMainlineNodeMapper;
        this.taskService = taskService;
        this.modelResolver = modelResolver;
        this.promptTemplates = promptTemplates;
        this.quotaService = quotaService;
        this.auditService = auditService;
        this.anchorService = anchorService;
        this.properties = properties;
    }

    // ------------------------------------------------------------------ 任务入口

    /** 发起候选 AI 精筛任务；referenceIds 为空表示处理当前核心论文下全部有效候选。 */
    public TaskRecord requestScreening(Long projectId, Long corePaperId, List<Long> referenceIds,
                                       Long userId, String roleCode) {
        paperService.requireAccessibleInProject(projectId, corePaperId, userId, roleCode);
        List<Long> selected = validateSelection(projectId, corePaperId, referenceIds);
        List<ReferencePaper> targets = loadTargets(projectId, corePaperId, selected);
        long candidateCount = targets.stream()
                .filter(item -> hasText(item.getTitle()) || hasText(item.getDoi()))
                .count();
        if (candidateCount == 0) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                    "该论文还没有可精筛的候选论文，请先执行向前追溯或向后追踪");
        }
        Long modelProfileId = modelResolver.resolveProfileId(userId, null, projectId, null);
        TaskRecord task = taskService.createCandidateScreeningTask(projectId, userId, corePaperId,
                modelProfileId, selected);
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("taskId", task.getId());
        detail.put("candidateCount", candidateCount);
        auditService.record(userId, "CANDIDATE_SCREENING_REQUEST", "PAPER", corePaperId, detail);
        log.info("候选论文 AI 精筛任务已请求 taskId={} projectId={} corePaperId={} candidates={}",
                task.getId(), projectId, corePaperId, candidateCount);
        return task;
    }

    // ------------------------------------------------------------------ 任务执行

    public void execute(TaskRecord task) {
        Long projectId = task.getProjectId();
        Long corePaperId = task.getBusinessId();
        Long userId = task.getUserId() == null ? task.getCreatedBy() : task.getUserId();
        if (projectId == null || corePaperId == null || userId == null) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "候选精筛任务缺少项目、论文或用户");
        }
        Paper paper = paperMapper.selectById(corePaperId);
        if (paper == null || (paper.getDeleted() != null && paper.getDeleted() != 0L)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "核心论文不存在或已删除");
        }
        List<Long> selected = parseSelectedIds(task.getOutputData());
        List<ReferencePaper> candidates = loadTargets(projectId, corePaperId, selected).stream()
                .filter(item -> hasText(item.getTitle()) || hasText(item.getDoi()))
                .toList();
        if (candidates.isEmpty()) {
            log.info("候选论文精筛任务没有可处理候选 taskId={} paperId={}", task.getId(), corePaperId);
            return;
        }

        EffectiveModelResolver.ResolvedModel model =
                modelResolver.resolveSnapshot(userId, task.getModelProfileId());
        log.info("候选论文精筛使用模型 taskId={} paperId={} profileId={} modelName={} billSource={}",
                task.getId(), corePaperId, model.profileId(), model.modelName(), model.billSource());

        String systemPrompt = promptTemplates.candidateScreening();
        List<KnowledgeAnchor> anchors = anchorService.extractAnchors(projectId, corePaperId, null);
        String coreContext = buildCoreContext(projectId, paper, anchors);
        int totalBatches = (candidates.size() + BATCH_SIZE - 1) / BATCH_SIZE;
        int succeededBatches = 0;
        int failedBatches = 0;
        int screenedCount = 0;
        List<String> batchErrors = new ArrayList<>();

        ModelCallContext.open(userId, null, task.getId(), TASK_TYPE);
        try {
            for (int batchIndex = 0; batchIndex < totalBatches; batchIndex++) {
                int from = batchIndex * BATCH_SIZE;
                int to = Math.min(candidates.size(), from + BATCH_SIZE);
                List<ReferencePaper> batch = new ArrayList<>(candidates.subList(from, to));
                String userPrompt = buildUserPrompt(coreContext, batch, batchIndex + 1, totalBatches);
                try {
                    quotaService.consume(userId, BUSINESS_TYPE, 1, "论文关联候选 AI 精筛");
                    String raw = model.client().complete(systemPrompt, userPrompt);
                    Map<Long, Screening> screenings = parseScreenings(raw, batch, anchors);
                    if (screenings.isEmpty()) {
                        throw new BusinessException(ResultCode.MODEL_CALL_FAILED, "模型未返回有效的候选精筛结果");
                    }
                    screenedCount += persistScreenings(batch, screenings, anchors, model, task, userId);
                    succeededBatches++;
                } catch (BusinessException ex) {
                    if (ex.getResultCode() == ResultCode.QUOTA_EXCEEDED) {
                        throw ex;
                    }
                    failedBatches++;
                    batchErrors.add("第 " + (batchIndex + 1) + " 批：" + safeMessage(ex));
                    log.warn("候选精筛批次失败 taskId={} batch={} error={}",
                            task.getId(), batchIndex + 1, safeMessage(ex));
                } catch (RuntimeException ex) {
                    failedBatches++;
                    batchErrors.add("第 " + (batchIndex + 1) + " 批：" + safeMessage(ex));
                    log.warn("候选精筛批次异常 taskId={} batch={} error={}",
                            task.getId(), batchIndex + 1, safeMessage(ex));
                }
                int progress = 10 + (int) Math.round(((batchIndex + 1) / (double) totalBatches) * 85);
                taskService.updateProgress(task.getId(), Math.min(95, progress));
            }
            if (succeededBatches == 0) {
                throw new BusinessException(ResultCode.MODEL_CALL_FAILED,
                        "候选 AI 精筛失败：" + summarizeErrors(batchErrors));
            }
            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("taskId", task.getId());
            detail.put("paperId", corePaperId);
            detail.put("candidateCount", candidates.size());
            detail.put("screenedCount", screenedCount);
            detail.put("succeededBatches", succeededBatches);
            detail.put("failedBatches", failedBatches);
            if (!batchErrors.isEmpty()) {
                detail.put("errors", batchErrors.size() > 5 ? batchErrors.subList(0, 5) : batchErrors);
            }
            auditService.record(userId, "CANDIDATE_SCREENING", "PAPER", corePaperId, detail);
            log.info("候选论文精筛完成 taskId={} paperId={} total={} screened={} batches={} failedBatches={}",
                    task.getId(), corePaperId, candidates.size(), screenedCount, totalBatches, failedBatches);
        } finally {
            ModelCallContext.clear();
        }
    }

    // ------------------------------------------------------------------ 提示词构建

    private String buildCoreContext(Long projectId, Paper paper, List<KnowledgeAnchor> anchors) {
        PaperSummary summary = latestCompletedSummary(paper.getId());
        Map<String, Object> content = summary == null ? null : parseMap(summary.getContent());
        StringBuilder prompt = new StringBuilder();
        prompt.append("【核心论文信息】\n");
        prompt.append("标题：").append(safeText(paper.getTitle(), "未提供")).append('\n');
        prompt.append("摘要：").append(truncate(safeText(paper.getAbstractText(), "未提供"), 1500)).append('\n');
        prompt.append("关键词：").append(truncate(safeText(paper.getKeywords(), "未提供"), 300)).append('\n');
        prompt.append("研究问题：").append(safeText(truncate(fieldText(content, "researchProblem"), MAX_FIELD_CHARS), "未提供")).append('\n');
        prompt.append("研究方法：").append(safeText(truncate(fieldText(content, "method"), MAX_FIELD_CHARS), "未提供")).append('\n');
        prompt.append("实验设计：").append(safeText(truncate(firstNonNull(fieldText(content, "experiments"),
                fieldText(content, "dataAndMaterials")), MAX_FIELD_CHARS), "未提供")).append('\n');
        if (content == null) {
            prompt.append("说明：核心论文暂无已完成的结构化摘要，研究问题/方法/实验设计以“未提供”标注，不得猜测。\n");
        }
        if (anchors != null && !anchors.isEmpty()) {
            prompt.append("\n【核心论文正式知识图谱知识锚点】（唯一允许引用的 knowledgeNodeId 清单）\n");
            for (KnowledgeAnchor anchor : anchors) {
                prompt.append("- knowledgeNodeId=").append(anchor.nodeId())
                        .append(" | 标题=").append(safeText(anchor.title(), "未命名"))
                        .append(" | 类型=").append(safeText(anchor.knowledgeType(), "UNKNOWN"))
                        .append(" | 类别=").append(safeText(anchor.category(), "METHOD"));
                if (hasText(anchor.englishName())) {
                    prompt.append(" | 英文名称=").append(anchor.englishName());
                }
                if (anchor.aliases() != null && !anchor.aliases().isEmpty()) {
                    prompt.append(" | 别名/缩写=").append(String.join("、", anchor.aliases()));
                }
                if (hasText(anchor.parentTitle())) {
                    prompt.append(" | 上位体系=").append(anchor.parentTitle());
                }
                if (hasText(anchor.description())) {
                    prompt.append(" | 描述=").append(truncate(anchor.description(), 260));
                }
                if (anchor.evidenceTexts() != null && !anchor.evidenceTexts().isEmpty()) {
                    prompt.append(" | 原文证据=").append(truncate(String.join("；", anchor.evidenceTexts()), 360));
                }
                prompt.append('\n');
            }
            String problem = anchorService.resolveResearchProblem(projectId, paper.getId(), paper);
            if (hasText(problem)) {
                prompt.append("核心研究问题：").append(truncate(problem, 500)).append('\n');
            }
        } else {
            prompt.append("\n说明：核心论文尚未审核通过正式知识图谱，本次没有可用的正式知识节点锚点；")
                    .append("只能依据摘要与下文研究主线作有限判断，不得输出 CONFIRMED，不得虚构 matchedKnowledgeNodeId。\n");
            String mainline = buildMainlineContext(projectId, paper.getId());
            if (!mainline.isBlank()) {
                prompt.append("\n【核心论文研究主线节点】\n").append(mainline);
            }
        }
        return prompt.toString();
    }

    private String buildMainlineContext(Long projectId, Long paperId) {
        List<PaperMainline> mains = paperMainlineMapper.selectList(new LambdaQueryWrapper<PaperMainline>()
                .eq(PaperMainline::getProjectId, projectId)
                .eq(PaperMainline::getPaperId, paperId)
                .eq(PaperMainline::getStatus, "READY")
                .eq(PaperMainline::getDeleted, 0L)
                .orderByDesc(PaperMainline::getId)
                .last("LIMIT 1"));
        if (mains == null || mains.isEmpty()) {
            return "";
        }
        List<PaperMainlineNode> nodes = paperMainlineNodeMapper.selectList(new LambdaQueryWrapper<PaperMainlineNode>()
                .eq(PaperMainlineNode::getMainlineId, mains.get(0).getId())
                .eq(PaperMainlineNode::getDeleted, 0L)
                .orderByAsc(PaperMainlineNode::getSortOrder)
                .orderByAsc(PaperMainlineNode::getId)
                .last("LIMIT 40"));
        if (nodes == null || nodes.isEmpty()) {
            return "";
        }
        StringBuilder builder = new StringBuilder();
        for (PaperMainlineNode node : nodes) {
            builder.append("- [").append(safeText(node.getStage(), "阶段")).append("] ")
                    .append(safeText(node.getTitle(), "未命名节点"));
            String summary = firstNonNull(node.getSummary(), node.getContent());
            if (hasText(summary)) {
                builder.append("：").append(truncate(summary, 200));
            }
            builder.append('\n');
        }
        return builder.toString();
    }

    private String buildUserPrompt(String coreContext, List<ReferencePaper> batch, int batchNo, int totalBatches) {
        StringBuilder prompt = new StringBuilder(coreContext);
        prompt.append("\n【候选论文列表】（第 ").append(batchNo).append('/').append(totalBatches)
                .append(" 批，共 ").append(batch.size()).append(" 条）\n");
        for (ReferencePaper candidate : batch) {
            prompt.append("\n---\n");
            prompt.append("candidateId=").append(candidate.getId()).append('\n');
            prompt.append("来源方向：").append(sourceDirectionText(candidate.getSourceType())).append('\n');
            prompt.append("标题：").append(safeText(candidate.getTitle(), "未提供")).append('\n');
            prompt.append("作者：").append(authorsText(candidate.getAuthors())).append('\n');
            prompt.append("年份：").append(candidate.getYear() == null ? "未提供" : candidate.getYear())
                    .append("；期刊/会议：").append(safeText(candidate.getJournal(), "未提供"))
                    .append("；DOI：").append(safeText(candidate.getDoi(), "未提供")).append('\n');
            prompt.append("文本可用范围：")
                    .append(hasText(candidate.getAbstractText())
                            ? "ABSTRACT_ONLY（仅标题、元数据与摘要，未获取论文全文）"
                            : "TITLE_ONLY（仅标题与元数据，无摘要与全文）")
                    .append('\n');
            prompt.append("摘要：").append(truncate(safeText(candidate.getAbstractText(), "未提供"), 1200)).append('\n');
            List<String> contexts = toStringList(candidate.getCitationContext());
            prompt.append("正文引用上下文：").append(contexts.isEmpty() ? "未提供"
                    : truncate(String.join(" ", contexts), 600)).append('\n');
        }
        prompt.append("\n请为以上全部 ").append(batch.size())
                .append(" 条候选逐条输出 JSON，candidateId 必须与输入一致，不要输出清单之外的候选。");
        return prompt.toString();
    }

    // ------------------------------------------------------------------ 解析与落库

    Map<Long, Screening> parseScreenings(String raw, List<ReferencePaper> batch, List<KnowledgeAnchor> anchors) {
        Map<Long, ReferencePaper> batchById = new LinkedHashMap<>();
        for (ReferencePaper reference : batch) {
            batchById.put(reference.getId(), reference);
        }
        Map<Long, KnowledgeAnchor> anchorById = new LinkedHashMap<>();
        Map<String, KnowledgeAnchor> anchorByTitle = new LinkedHashMap<>();
        if (anchors != null) {
            for (KnowledgeAnchor anchor : anchors) {
                if (anchor.nodeId() != null) {
                    anchorById.put(anchor.nodeId(), anchor);
                }
                String titleKey = CandidateRules.normalizeTitle(anchor.title());
                if (titleKey != null) {
                    anchorByTitle.put(titleKey, anchor);
                }
                String canonicalKey = CandidateRules.normalizeTitle(anchor.canonicalName());
                if (canonicalKey != null) {
                    anchorByTitle.putIfAbsent(canonicalKey, anchor);
                }
            }
        }
        Map<String, Object> root = parseMap(raw);
        if (root == null) {
            return Map.of();
        }
        Object rawList = root.get("candidates");
        if (!(rawList instanceof List<?>)) {
            rawList = root.get("results");
        }
        if (!(rawList instanceof List<?>) && root.containsKey("candidateId")) {
            rawList = List.of(root);
        }
        if (!(rawList instanceof List<?> list)) {
            return Map.of();
        }
        Map<Long, Screening> result = new LinkedHashMap<>();
        for (Object element : list) {
            if (!(element instanceof Map<?, ?> item)) {
                continue;
            }
            Long candidateId = longValue(item.get("candidateId"));
            if (candidateId == null && batch.size() == 1 && list.size() == 1) {
                candidateId = batch.get(0).getId();
            }
            if (candidateId == null || !batchById.containsKey(candidateId) || result.containsKey(candidateId)) {
                continue;
            }
            ReferencePaper candidate = batchById.get(candidateId);

            String connectionType = upper(text(item.get("connectionType")));
            if (connectionType == null || !CONNECTION_TYPES.contains(connectionType)) {
                connectionType = "NONE";
            }
            Long matchedNodeId = longValue(firstNonNullValue(item, "matchedKnowledgeNodeId", "knowledgeNodeId"));
            String matchedNodeTitle = text(firstNonNullValue(item, "matchedKnowledgeNodeTitle", "knowledgeNodeTitle"));
            KnowledgeAnchor anchor = matchedNodeId == null ? null : anchorById.get(matchedNodeId);
            if (anchor == null && matchedNodeId == null && matchedNodeTitle != null) {
                // 仅在模型未给出节点 ID 时按标题回查；显式给出不存在的节点 ID 视为编造，直接拒绝
                anchor = anchorByTitle.get(CandidateRules.normalizeTitle(matchedNodeTitle));
            }
            if (anchor == null && matchedNodeId == null && matchedNodeTitle == null
                    && "A".equals(connectionType) && anchors != null && anchors.size() == 1) {
                anchor = anchors.get(0);
            }
            if (anchor != null) {
                matchedNodeId = anchor.nodeId();
                matchedNodeTitle = anchor.title();
            }
            boolean hasValidAnchor = anchor != null;
            if (!hasValidAnchor) {
                connectionType = "NONE";
            }
            if ("NONE".equals(connectionType)) {
                // 无可靠关联时不保留“对应知识节点”，避免界面误读为已建立关联
                anchor = null;
                matchedNodeId = null;
                matchedNodeTitle = null;
                hasValidAnchor = false;
            }

            double sameEntity = clamp(firstNonNullDouble(item, 0d,
                    "sameEntityStrength", "sameEntityScore", "entityStrength"));
            double family = clamp(firstNonNullDouble(item, 0d,
                    "familyMemberStrength", "familyStrength", "familyScore"));
            double variant = clamp(firstNonNullDouble(item, 0d,
                    "variantStrength", "variantScore"));
            double problem = clamp(firstNonNullDouble(item, 0d,
                    "problemSimilarity", "problemScore", "sameProblemSimilarity"));
            double routeValue = clamp(firstNonNullDouble(item, 0d,
                    "routeComparisonValue", "routeValue", "comparisonValue"));
            // 兼容旧模型输出（仅内容/方法两类相关性）：保守映射，不直接当作 A/B/C 强关联
            if (item.get("sameEntityStrength") == null && item.get("sameEntityScore") == null
                    && item.get("contentRelevance") != null && item.get("methodRelevance") != null) {
                problem = clamp(firstNonNullDouble(item, 0d, "contentRelevance"));
                routeValue = clamp(firstNonNullDouble(item, 0d, "methodRelevance"));
            }

            double score = weightedScore(connectionType, sameEntity, family, variant, problem, routeValue);
            String evidenceCompleteness = evidenceCompleteness(candidate);
            int highThreshold = Math.max(1, properties.getKnowledgeRecommendHigh());
            int mediumThreshold = Math.max(0, properties.getKnowledgeRecommendMedium());
            int supplementThreshold = Math.max(0, properties.getKnowledgeRecommendSupplement());
            if ("D".equals(connectionType)) {
                // D 类仅作为补充推荐，不进入“明确知识关联/高度相关”区间
                score = Math.min(score, Math.max(0, mediumThreshold - 1));
            }
            if ("ABSTRACT_ONLY".equals(evidenceCompleteness)) {
                score = Math.min(score, Math.max(0, highThreshold - 1));
            } else if ("TITLE_ONLY".equals(evidenceCompleteness)) {
                score = Math.min(score, Math.max(0, mediumThreshold - 1));
            } else if ("NONE".equals(evidenceCompleteness)) {
                score = 0d;
            }
            if (!hasValidAnchor || "NONE".equals(connectionType)) {
                score = Math.min(score, Math.max(0, supplementThreshold - 1));
            }
            BigDecimal associationScore = BigDecimal.valueOf(clamp(score)).setScale(2, RoundingMode.HALF_UP);
            String recommendationLevel = recommendationLevel(associationScore.doubleValue());

            String candidateMethod = text(item.get("candidateMethod"));
            String coreMethod = text(item.get("coreMethod"));
            String technicalComparison = text(item.get("technicalComparison"));
            String associationReason = truncate(firstNonNull(text(item.get("associationReason")),
                    firstNonNull(text(item.get("reason")), technicalComparison)), MAX_REASON_CHARS);
            if (associationReason == null) {
                if ("NONE".equals(connectionType)) {
                    associationReason = "未发现与核心论文正式知识节点可靠对应的关联证据。";
                } else {
                    associationReason = "关联类型 " + connectionType
                            + (technicalComparison == null ? "，模型未提供更详细说明。" : "：" + technicalComparison);
                }
            }
            String coreEvidence = truncate(text(item.get("coreEvidence")), MAX_REASON_CHARS);
            if (coreEvidence == null && anchor != null && anchor.evidenceTexts() != null
                    && !anchor.evidenceTexts().isEmpty()) {
                coreEvidence = truncate(String.join("；", anchor.evidenceTexts()), MAX_REASON_CHARS);
            }
            if (coreEvidence == null) {
                coreEvidence = anchor == null ? "未匹配到正式知识节点，无核心论文原文证据"
                        : "核心知识节点未提供原文证据片段";
            }
            String candidateEvidence = truncate(text(item.get("candidateEvidence")), MAX_REASON_CHARS);
            if ("TITLE_ONLY".equals(evidenceCompleteness) || "NONE".equals(evidenceCompleteness)) {
                // 服务端按实际输入范围兜底，防止模型在只有标题元数据时声称引用摘要/全文
                candidateEvidence = hasText(candidate.getTitle())
                        ? "仅获取到候选论文标题与元数据，暂无摘要或全文证据"
                        : "无可用候选论文证据";
            } else if (candidateEvidence == null) {
                candidateEvidence = truncate("候选论文摘要：" + candidate.getAbstractText(), MAX_REASON_CHARS);
            }

            String confidence = upper(text(item.get("confidence")));
            if (confidence == null || !CONFIDENCES.contains(confidence)) {
                confidence = "LOW";
            }
            if (!hasValidAnchor) {
                confidence = "LOW";
            } else if ("TITLE_ONLY".equals(evidenceCompleteness) || "NONE".equals(evidenceCompleteness)) {
                confidence = "LOW";
            } else if ("ABSTRACT_ONLY".equals(evidenceCompleteness) && "HIGH".equals(confidence)) {
                confidence = "MEDIUM";
            }
            if ("C".equals(connectionType) && !"FULL_TEXT".equals(evidenceCompleteness)
                    && "HIGH".equals(confidence)) {
                confidence = "MEDIUM";
            }

            String verificationStatus = upper(text(item.get("verificationStatus")));
            if (verificationStatus == null || !VERIFICATION_STATUSES.contains(verificationStatus)) {
                verificationStatus = "PENDING_VERIFY";
            }
            // 当前精筛输入最多只有标题/摘要，不允许直接标记为已确认；需后续图谱节点级验证
            if (!hasValidAnchor) {
                verificationStatus = "NOT_VERIFIED";
            } else if (!"FULL_TEXT".equals(evidenceCompleteness) || "C".equals(connectionType)) {
                verificationStatus = "PENDING_VERIFY";
            }

            String yearValue = upper(text(item.get("yearValue")));
            if (yearValue == null || !YEAR_VALUES.contains(yearValue)) {
                yearValue = "NORMAL";
            }

            BigDecimal contentScore = BigDecimal.valueOf(round2(problem)).setScale(2, RoundingMode.HALF_UP);
            BigDecimal methodScore = BigDecimal.valueOf(round2(Math.max(sameEntity, variant)))
                    .setScale(2, RoundingMode.HALF_UP);
            String relevanceType = legacyRelevanceType(connectionType, problem, methodScore.doubleValue());
            String matchedNodeType = anchor == null ? null : anchor.knowledgeType();

            Map<String, Object> rawSnapshot = new LinkedHashMap<>();
            rawSnapshot.put("connectionType", connectionType);
            rawSnapshot.put("matchedKnowledgeNodeId", matchedNodeId);
            rawSnapshot.put("matchedKnowledgeNodeTitle", matchedNodeTitle);
            rawSnapshot.put("matchedKnowledgeNodeType", matchedNodeType);
            rawSnapshot.put("sameEntityStrength", round2(sameEntity));
            rawSnapshot.put("familyMemberStrength", round2(family));
            rawSnapshot.put("variantStrength", round2(variant));
            rawSnapshot.put("problemSimilarity", round2(problem));
            rawSnapshot.put("routeComparisonValue", round2(routeValue));
            rawSnapshot.put("associationScore", associationScore);
            rawSnapshot.put("recommendationLevel", recommendationLevel);
            rawSnapshot.put("evidenceCompleteness", evidenceCompleteness);
            rawSnapshot.put("verificationStatus", verificationStatus);
            rawSnapshot.put("candidateMethod", candidateMethod);
            rawSnapshot.put("coreMethod", coreMethod);
            rawSnapshot.put("technicalComparison", technicalComparison);
            rawSnapshot.put("associationReason", associationReason);
            rawSnapshot.put("coreEvidence", coreEvidence);
            rawSnapshot.put("candidateEvidence", candidateEvidence);
            rawSnapshot.put("yearValue", yearValue);
            rawSnapshot.put("confidence", confidence);
            rawSnapshot.put("legacyContentRelevance", contentScore);
            rawSnapshot.put("legacyMethodRelevance", methodScore);
            rawSnapshot.put("legacyRelevanceType", relevanceType);
            result.put(candidateId, new Screening(candidateId, connectionType, associationScore,
                    recommendationLevel, matchedNodeId, matchedNodeTitle, matchedNodeType,
                    associationReason, coreEvidence, candidateEvidence, evidenceCompleteness,
                    verificationStatus, contentScore, methodScore, relevanceType, yearValue,
                    associationReason, confidence, rawSnapshot));
        }
        return result;
    }

    private int persistScreenings(List<ReferencePaper> batch, Map<Long, Screening> screenings,
                                  List<KnowledgeAnchor> anchors, EffectiveModelResolver.ResolvedModel model,
                                  TaskRecord task, Long userId) {
        int count = 0;
        for (ReferencePaper candidate : batch) {
            Screening screening = screenings.get(candidate.getId());
            if (screening == null) {
                continue;
            }
            LocalDateTime now = LocalDateTime.now();
            Map<String, Object> snapshot = new LinkedHashMap<>();
            snapshot.put("taskId", task.getId());
            snapshot.put("modelProfileId", model.profileId());
            snapshot.put("modelName", model.modelName());
            snapshot.put("provider", model.provider());
            snapshot.put("billSource", model.billSource());
            snapshot.put("screenedAt", now.toString());
            snapshot.put("anchorCount", anchors == null ? 0 : anchors.size());
            snapshot.put("screening", screening.raw());
            String snapshotJson = JsonUtils.toJson(snapshot);
            String associationSnapshotJson = JsonUtils.toJson(snapshot);

            String yearPriority = candidate.getYearPriority();
            if (yearPriority == null || yearPriority.isBlank()) {
                yearPriority = CandidateRules.yearPriority(candidate.getYear());
            }
            ReferencePaper patch = new ReferencePaper();
            patch.setId(candidate.getId());
            // 新关联字段
            patch.setConnectionType(screening.connectionType());
            patch.setAssociationScore(screening.associationScore());
            patch.setRecommendationLevel(screening.recommendationLevel());
            patch.setMatchedKnowledgeNodeId(screening.matchedKnowledgeNodeId());
            patch.setMatchedKnowledgeNodeTitle(screening.matchedKnowledgeNodeTitle());
            patch.setMatchedKnowledgeNodeType(screening.matchedKnowledgeNodeType());
            patch.setAssociationReason(screening.associationReason());
            patch.setCoreEvidence(screening.coreEvidence());
            patch.setCandidateEvidence(screening.candidateEvidence());
            patch.setEvidenceCompleteness(screening.evidenceCompleteness());
            patch.setVerificationStatus(screening.verificationStatus());
            patch.setAssociationSnapshot(associationSnapshotJson);
            patch.setAssociationUpdatedAt(now);
            // 兼容旧字段
            patch.setContentRelevance(screening.contentRelevance());
            patch.setMethodRelevance(screening.methodRelevance());
            patch.setRelevanceType(screening.relevanceType());
            patch.setYearPriority(yearPriority);
            patch.setScreeningReason(screening.reason());
            patch.setScreeningConfidence(screening.confidence());
            patch.setScreeningSnapshot(snapshotJson);
            patch.setUpdatedAt(now);
            patch.setUpdatedBy(userId);
            referencePaperMapper.updateById(patch);

            candidate.setConnectionType(screening.connectionType());
            candidate.setAssociationScore(screening.associationScore());
            candidate.setRecommendationLevel(screening.recommendationLevel());
            candidate.setMatchedKnowledgeNodeId(screening.matchedKnowledgeNodeId());
            candidate.setMatchedKnowledgeNodeTitle(screening.matchedKnowledgeNodeTitle());
            candidate.setMatchedKnowledgeNodeType(screening.matchedKnowledgeNodeType());
            candidate.setAssociationReason(screening.associationReason());
            candidate.setCoreEvidence(screening.coreEvidence());
            candidate.setCandidateEvidence(screening.candidateEvidence());
            candidate.setEvidenceCompleteness(screening.evidenceCompleteness());
            candidate.setVerificationStatus(screening.verificationStatus());
            candidate.setAssociationSnapshot(associationSnapshotJson);
            candidate.setAssociationUpdatedAt(now);
            candidate.setContentRelevance(screening.contentRelevance());
            candidate.setMethodRelevance(screening.methodRelevance());
            candidate.setRelevanceType(screening.relevanceType());
            candidate.setYearPriority(yearPriority);
            candidate.setScreeningReason(screening.reason());
            candidate.setScreeningConfidence(screening.confidence());
            candidate.setScreeningSnapshot(snapshotJson);
            count++;
        }
        return count;
    }

    /**
     * 按配置权重计算综合评分：只取「当前关联类型的主维度 + 研究问题 + 技术路线比较价值」，
     * 并按这三部分的有效权重归一化，避免把同一关联事实在 A/B/C 之间重复计分；
     * NONE 或无有效核心知识节点锚点直接为 0，防止仅凭主题相似获得高分。
     */
    private double weightedScore(String connectionType, double sameEntity, double family,
                                 double variant, double problem, double routeValue) {
        double wSame = Math.max(0, properties.getKnowledgeWeightSameEntity());
        double wFamily = Math.max(0, properties.getKnowledgeWeightFamily());
        double wVariant = Math.max(0, properties.getKnowledgeWeightVariant());
        double wProblem = Math.max(0, properties.getKnowledgeWeightProblem());
        double wRoute = Math.max(0, properties.getKnowledgeWeightRouteValue());
        double weighted;
        double weights;
        if ("A".equals(connectionType)) {
            weighted = sameEntity * wSame + problem * wProblem + routeValue * wRoute;
            weights = wSame + wProblem + wRoute;
        } else if ("B".equals(connectionType)) {
            weighted = family * wFamily + problem * wProblem + routeValue * wRoute;
            weights = wFamily + wProblem + wRoute;
        } else if ("C".equals(connectionType)) {
            weighted = variant * wVariant + problem * wProblem + routeValue * wRoute;
            weights = wVariant + wProblem + wRoute;
        } else if ("D".equals(connectionType)) {
            weighted = problem * wProblem + routeValue * wRoute;
            weights = wProblem + wRoute;
        } else {
            return 0d;
        }
        if (weights <= 0) {
            return 0d;
        }
        return clamp(weighted / weights);
    }

    private String recommendationLevel(double score) {
        int high = Math.max(1, properties.getKnowledgeRecommendHigh());
        int medium = Math.max(0, properties.getKnowledgeRecommendMedium());
        int supplement = Math.max(0, properties.getKnowledgeRecommendSupplement());
        if (score >= high) {
            return "HIGH";
        }
        if (score >= medium) {
            return "MEDIUM";
        }
        if (score >= supplement) {
            return "SUPPLEMENT";
        }
        return "NOT_RECOMMENDED";
    }

    private String evidenceCompleteness(ReferencePaper candidate) {
        if (candidate == null) {
            return "NONE";
        }
        if (hasText(candidate.getAbstractText())) {
            return "ABSTRACT_ONLY";
        }
        if (hasText(candidate.getTitle()) || hasText(candidate.getDoi())) {
            return "TITLE_ONLY";
        }
        return "NONE";
    }

    private String legacyRelevanceType(String connectionType, double problem, double method) {
        if ("A".equals(connectionType) || "B".equals(connectionType) || "C".equals(connectionType)) {
            return problem >= 60d ? "BOTH" : "METHOD";
        }
        if ("D".equals(connectionType)) {
            return "CONTENT";
        }
        return deriveRelevanceType(problem, method);
    }

    private String sourceDirectionText(String sourceType) {
        if (CandidateRules.SOURCE_CITING.equals(sourceType)) {
            return "CITING（引用核心论文的后续研究）";
        }
        if (CandidateRules.SOURCE_KNOWLEDGE.equals(sourceType)) {
            return "KNOWLEDGE（基于核心论文正式知识节点多路检索）";
        }
        if (CandidateRules.SOURCE_MANUAL.equals(sourceType)) {
            return "MANUAL（手动导入）";
        }
        return "REFERENCE（核心论文的参考文献）";
    }

    private Object firstNonNullValue(Map<?, ?> map, String... keys) {
        for (String key : keys) {
            Object value = map.get(key);
            if (value != null && !String.valueOf(value).isBlank()) {
                return value;
            }
        }
        return null;
    }

    private double firstNonNullDouble(Map<?, ?> map, double fallback, String... keys) {
        Object value = firstNonNullValue(map, keys);
        Double parsed = doubleValue(value);
        return parsed == null ? fallback : parsed;
    }

    private double round2(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }

    private String deriveRelevanceType(double content, double method) {
        boolean contentRelated = content >= 60d;
        boolean methodRelated = method >= 60d;
        if (contentRelated && methodRelated) {
            return "BOTH";
        }
        if (contentRelated) {
            return "CONTENT";
        }
        if (methodRelated) {
            return "METHOD";
        }
        return "GENERAL";
    }

    // ------------------------------------------------------------------ 目标与辅助

    private List<Long> validateSelection(Long projectId, Long corePaperId, List<Long> referenceIds) {
        if (referenceIds == null) {
            return null;
        }
        List<Long> uniqueIds = referenceIds.stream().filter(Objects::nonNull).distinct().toList();
        if (uniqueIds.isEmpty()) {
            return null;
        }
        Long count = referencePaperMapper.selectCount(new LambdaQueryWrapper<ReferencePaper>()
                .eq(ReferencePaper::getProjectId, projectId)
                .eq(ReferencePaper::getCorePaperId, corePaperId)
                .eq(ReferencePaper::getDeleted, 0L)
                .in(ReferencePaper::getId, uniqueIds));
        if (count == null || count.longValue() != uniqueIds.size()) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "部分候选不属于当前核心论文或已删除");
        }
        return uniqueIds;
    }

    private List<ReferencePaper> loadTargets(Long projectId, Long corePaperId, List<Long> selectedIds) {
        LambdaQueryWrapper<ReferencePaper> wrapper = new LambdaQueryWrapper<ReferencePaper>()
                .eq(ReferencePaper::getProjectId, projectId)
                .eq(ReferencePaper::getCorePaperId, corePaperId)
                .eq(ReferencePaper::getDeleted, 0L)
                .orderByAsc(ReferencePaper::getId);
        if (selectedIds != null && !selectedIds.isEmpty()) {
            wrapper.in(ReferencePaper::getId, selectedIds);
        }
        List<ReferencePaper> rows = referencePaperMapper.selectList(wrapper);
        return rows == null ? List.of() : rows;
    }

    private List<Long> parseSelectedIds(String outputData) {
        Map<String, Object> map = parseMap(outputData);
        if (map == null) {
            return null;
        }
        Object raw = map.get("candidateIds");
        if (!(raw instanceof List<?> list)) {
            raw = map.get("referenceIds");
        }
        if (!(raw instanceof List<?> list)) {
            return null;
        }
        List<Long> ids = new ArrayList<>();
        for (Object element : list) {
            Long id = longValue(element);
            if (id != null && !ids.contains(id)) {
                ids.add(id);
            }
        }
        return ids.isEmpty() ? null : ids;
    }

    private PaperSummary latestCompletedSummary(Long paperId) {
        List<PaperSummary> rows = paperSummaryMapper.selectList(new LambdaQueryWrapper<PaperSummary>()
                .eq(PaperSummary::getPaperId, paperId)
                .eq(PaperSummary::getSummaryType, SUMMARY_TYPE_STRUCTURED)
                .eq(PaperSummary::getStatus, SUMMARY_STATUS_COMPLETED)
                .eq(PaperSummary::getDeleted, 0L)
                .orderByDesc(PaperSummary::getVersion)
                .orderByDesc(PaperSummary::getId)
                .last("LIMIT 1"));
        return rows == null || rows.isEmpty() ? null : rows.get(0);
    }

    private Map<String, Object> parseMap(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        int start = json.indexOf('{');
        int end = json.lastIndexOf('}');
        if (start < 0 || end <= start) {
            return null;
        }
        try {
            Map<?, ?> parsed = JsonUtils.fromJson(json.substring(start, end + 1), Map.class);
            if (parsed == null || parsed.isEmpty()) {
                return null;
            }
            Map<String, Object> result = new LinkedHashMap<>();
            parsed.forEach((key, value) -> result.put(String.valueOf(key), value));
            return result;
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private String fieldText(Map<String, Object> content, String key) {
        if (content == null) {
            return null;
        }
        String text = flatten(content.get(key));
        return text == null || text.isBlank() ? null : text;
    }

    private String flatten(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof String text) {
            return text.trim().isEmpty() ? null : text.trim();
        }
        if (value instanceof List<?> list) {
            String joined = list.stream().map(this::flatten).filter(Objects::nonNull)
                    .collect(Collectors.joining("；"));
            return joined.isEmpty() ? null : joined;
        }
        if (value instanceof Map<?, ?>) {
            return JsonUtils.toJson(value);
        }
        return String.valueOf(value);
    }

    private List<String> toStringList(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            String[] values = JsonUtils.fromJson(json, String[].class);
            return values == null ? List.of() : Arrays.asList(values);
        } catch (RuntimeException ex) {
            return List.of();
        }
    }

    private String authorsText(String authorsJson) {
        List<String> authors = toStringList(authorsJson);
        return authors.isEmpty() ? "未提供" : truncate(String.join("、", authors), 300);
    }

    private String firstNonNull(String first, String second) {
        return first != null && !first.isBlank() ? first : second;
    }

    private String joinReasons(String contentReason, String methodReason) {
        List<String> parts = new ArrayList<>();
        if (hasText(contentReason)) {
            parts.add("内容相关：" + contentReason.trim());
        }
        if (hasText(methodReason)) {
            parts.add("方法相关：" + methodReason.trim());
        }
        return parts.isEmpty() ? null : String.join("；", parts);
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private String text(Object value) {
        if (value == null) {
            return null;
        }
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? null : text;
    }

    private String upper(String value) {
        return value == null ? null : value.toUpperCase(Locale.ROOT);
    }

    private Long longValue(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        String text = text(value);
        if (text == null) {
            return null;
        }
        try {
            return Long.parseLong(text);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private Double doubleValue(Object value) {
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        String text = text(value);
        if (text == null) {
            return null;
        }
        try {
            return Double.parseDouble(text);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private double clamp(double value) {
        return Math.max(0d, Math.min(100d, value));
    }

    private String safeText(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    private String truncate(String value, int maxChars) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        return trimmed.length() > maxChars ? trimmed.substring(0, maxChars) + "…" : trimmed;
    }

    private String safeMessage(Throwable throwable) {
        if (throwable == null) {
            return "未知错误";
        }
        String message = throwable.getMessage();
        return message == null || message.isBlank() ? throwable.getClass().getSimpleName() : message;
    }

    private String summarizeErrors(List<String> errors) {
        if (errors.isEmpty()) {
            return "模型调用失败";
        }
        String joined = String.join("；", errors);
        return joined.length() > 400 ? joined.substring(0, 400) + "…" : joined;
    }

    record Screening(Long candidateId, String connectionType, BigDecimal associationScore,
                     String recommendationLevel, Long matchedKnowledgeNodeId,
                     String matchedKnowledgeNodeTitle, String matchedKnowledgeNodeType,
                     String associationReason, String coreEvidence, String candidateEvidence,
                     String evidenceCompleteness, String verificationStatus,
                     BigDecimal contentRelevance, BigDecimal methodRelevance,
                     String relevanceType, String yearValue, String reason, String confidence,
                     Map<String, Object> raw) {
    }
}
