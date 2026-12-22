package com.researchos.reference.analysis;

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
import com.researchos.quota.QuotaService;
import com.researchos.reference.ReferencePaper;
import com.researchos.reference.mapper.ReferencePaperMapper;
import com.researchos.reference.search.MatchConfidenceEvaluator;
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
 * 引用文献匹配定级与 AI 重要程度分析（阶段 4，指令 §2.4 / §2.5）。
 *
 * 1. 匹配定级：按检索结果与原始元数据计算 HIGH / MEDIUM / LOW，同步修正 match_status；
 * 2. AI 分析：读取核心论文标题、摘要、研究问题、方法、实验设计与参考文献元数据、摘要、正文引用上下文，
 *    经统一模型解析（EffectiveModelResolver）与埋点客户端（InstrumentedModelClient）调用，写入任务与额度体系；
 * 3. 评分权重由 ReferenceAnalysisProperties 配置，后端按五维分数重新加权计算总分；
 * 4. 缺少引用上下文时强制置信度 LOW；AI 失败时保留引用文献元数据与匹配结果，仍可查看全部文献。
 */
@Service
public class ReferenceAnalysisService {

    private static final Logger log = LoggerFactory.getLogger(ReferenceAnalysisService.class);

    public static final String TASK_TYPE = "REFERENCE_ANALYSIS";
    private static final String BUSINESS_TYPE = "REFERENCE_ANALYSIS";
    private static final String SUMMARY_TYPE_STRUCTURED = "STRUCTURED";
    private static final String SUMMARY_STATUS_COMPLETED = "COMPLETED";
    private static final String DEFAULT_CITATION_TYPE = "一般参考";
    private static final String DEFAULT_REASON = "信息不足，未能生成推荐理由";
    private static final int MAX_REASON_CHARS = 2000;
    private static final int MAX_REFERENCE_RAW_CHARS = 300;
    private static final int MAX_FIELD_CHARS = 800;

    private static final Set<String> LEVELS = Set.of("CORE", "IMPORTANT", "NORMAL");
    private static final Set<String> CONFIDENCES = Set.of("HIGH", "MEDIUM", "LOW");
    private static final Set<String> CITATION_TYPES = Set.of(
            "理论基础", "方法或模型来源", "核心技术依据", "对比基线",
            "研究问题依据", "实验设计或指标依据", "背景介绍", "一般参考");

    private final PaperService paperService;
    private final PaperMapper paperMapper;
    private final PaperSummaryMapper paperSummaryMapper;
    private final ReferencePaperMapper referencePaperMapper;
    private final TaskService taskService;
    private final EffectiveModelResolver modelResolver;
    private final PromptTemplates promptTemplates;
    private final QuotaService quotaService;
    private final AuditService auditService;
    private final MatchConfidenceEvaluator matchConfidenceEvaluator;
    private final ReferenceAnalysisProperties properties;

    public ReferenceAnalysisService(PaperService paperService, PaperMapper paperMapper,
                                    PaperSummaryMapper paperSummaryMapper,
                                    ReferencePaperMapper referencePaperMapper, TaskService taskService,
                                    EffectiveModelResolver modelResolver, PromptTemplates promptTemplates,
                                    QuotaService quotaService, AuditService auditService,
                                    MatchConfidenceEvaluator matchConfidenceEvaluator,
                                    ReferenceAnalysisProperties properties) {
        this.paperService = paperService;
        this.paperMapper = paperMapper;
        this.paperSummaryMapper = paperSummaryMapper;
        this.referencePaperMapper = referencePaperMapper;
        this.taskService = taskService;
        this.modelResolver = modelResolver;
        this.promptTemplates = promptTemplates;
        this.quotaService = quotaService;
        this.auditService = auditService;
        this.matchConfidenceEvaluator = matchConfidenceEvaluator;
        this.properties = properties;
    }

    // ------------------------------------------------------------------ 任务入口

    /**
     * 发起分析任务。进行中的同项目/论文/模型任务直接复用；referenceIds 为空表示处理全部有效引用文献。
     */
    public TaskRecord requestAnalysis(Long projectId, Long corePaperId, List<Long> referenceIds,
                                      Long userId, String roleCode) {
        paperService.requireAccessibleInProject(projectId, corePaperId, userId, roleCode);
        List<Long> selected = validateSelection(projectId, corePaperId, referenceIds);
        List<ReferencePaper> targets = loadTargets(projectId, corePaperId, selected);
        if (targets.isEmpty()) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                    "该论文还没有引用文献，请先提取参考文献");
        }
        Long modelProfileId = modelResolver.resolveProfileId(userId, null, projectId, null);
        TaskRecord task = taskService.createReferenceAnalysisTask(projectId, userId, corePaperId,
                modelProfileId, selected);
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("taskId", task.getId());
        detail.put("referenceCount", targets.size());
        auditService.record(userId, "REFERENCE_ANALYSIS_REQUEST", "PAPER", corePaperId, detail);
        log.info("引用文献分析任务已请求 taskId={} projectId={} corePaperId={} referenceCount={}",
                task.getId(), projectId, corePaperId, targets.size());
        return task;
    }

    // ------------------------------------------------------------------ 任务执行

    /**
     * Worker 执行入口：先修正匹配定级（确定性），再分批调用 AI 计算重要程度。
     * 单批 AI 失败不影响其他批次；全部批次失败抛出异常由任务中心标记 FAILED，
     * 已入库的文献元数据、检索结果与匹配等级仍然完整可查。
     */
    public void execute(TaskRecord task) {
        Long projectId = task.getProjectId();
        Long corePaperId = task.getBusinessId();
        Long userId = task.getUserId() == null ? task.getCreatedBy() : task.getUserId();
        if (projectId == null || corePaperId == null || userId == null) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "引用文献分析任务缺少项目、文献或用户");
        }
        Paper paper = paperMapper.selectById(corePaperId);
        if (paper == null || (paper.getDeleted() != null && paper.getDeleted() != 0L)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "核心论文不存在或已删除");
        }
        List<Long> selected = parseSelectedIds(task.getOutputData());
        List<ReferencePaper> references = loadTargets(projectId, corePaperId, selected);
        if (references.isEmpty()) {
            log.info("引用文献分析任务没有可处理文献 taskId={} paperId={}", task.getId(), corePaperId);
            return;
        }

        EffectiveModelResolver.ResolvedModel model =
                modelResolver.resolveSnapshot(userId, task.getModelProfileId());
        log.info("引用文献重要程度分析使用模型 taskId={} paperId={} profileId={} modelName={} billSource={}",
                task.getId(), corePaperId, model.profileId(), model.modelName(), model.billSource());

        CoreContext core = buildCoreContext(paper);
        String systemPrompt = buildSystemPrompt();
        int batchSize = Math.max(1, Math.min(properties.getBatchSize(), 30));
        int totalBatches = (references.size() + batchSize - 1) / batchSize;
        int succeededBatches = 0;
        int failedBatches = 0;
        int analyzedCount = 0;
        List<String> batchErrors = new ArrayList<>();

        ModelCallContext.open(userId, null, task.getId(), TASK_TYPE);
        try {
            int refreshed = refreshMatchConfidence(references, userId);
            taskService.updateProgress(task.getId(), 15);

            for (int batchIndex = 0; batchIndex < totalBatches; batchIndex++) {
                int from = batchIndex * batchSize;
                int to = Math.min(references.size(), from + batchSize);
                List<ReferencePaper> batch = new ArrayList<>(references.subList(from, to));
                String userPrompt = buildUserPrompt(core, batch, batchIndex + 1, totalBatches);
                try {
                    quotaService.consume(userId, BUSINESS_TYPE, 1, "引用文献 AI 重要程度分析");
                    String raw = model.client().complete(systemPrompt, userPrompt);
                    Map<Long, Recommendation> recommendations = parseRecommendations(raw, batch);
                    if (recommendations.isEmpty()) {
                        throw new BusinessException(ResultCode.MODEL_CALL_FAILED,
                                "模型未返回有效的参考文献重要度结果");
                    }
                    analyzedCount += persistRecommendations(batch, recommendations, model, task, userId);
                    succeededBatches++;
                } catch (BusinessException ex) {
                    if (ex.getResultCode() == ResultCode.QUOTA_EXCEEDED) {
                        throw ex;
                    }
                    failedBatches++;
                    batchErrors.add("第 " + (batchIndex + 1) + " 批：" + safeMessage(ex));
                    log.warn("引用文献 AI 分析批次失败 taskId={} batch={} error={}",
                            task.getId(), batchIndex + 1, safeMessage(ex));
                } catch (RuntimeException ex) {
                    failedBatches++;
                    batchErrors.add("第 " + (batchIndex + 1) + " 批：" + safeMessage(ex));
                    log.warn("引用文献 AI 分析批次异常 taskId={} batch={} error={}",
                            task.getId(), batchIndex + 1, safeMessage(ex));
                }
                int progress = 15 + (int) Math.round(((batchIndex + 1) / (double) totalBatches) * 80);
                taskService.updateProgress(task.getId(), Math.min(95, progress));
            }

            if (succeededBatches == 0) {
                throw new BusinessException(ResultCode.MODEL_CALL_FAILED,
                        "AI 重要程度分析失败：" + summarizeErrors(batchErrors));
            }

            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("taskId", task.getId());
            detail.put("paperId", corePaperId);
            detail.put("referenceCount", references.size());
            detail.put("analyzedCount", analyzedCount);
            detail.put("matchRefreshed", refreshed);
            detail.put("succeededBatches", succeededBatches);
            detail.put("failedBatches", failedBatches);
            if (!batchErrors.isEmpty()) {
                detail.put("errors", batchErrors.size() > 5 ? batchErrors.subList(0, 5) : batchErrors);
            }
            auditService.record(userId, "REFERENCE_ANALYSIS", "PAPER", corePaperId, detail);
            log.info("引用文献重要程度分析完成 taskId={} paperId={} total={} analyzed={} batches={} failedBatches={}",
                    task.getId(), corePaperId, references.size(), analyzedCount, totalBatches, failedBatches);
        } finally {
            ModelCallContext.clear();
        }
    }

    // ------------------------------------------------------------------ 匹配定级

    private int refreshMatchConfidence(List<ReferencePaper> references, Long userId) {
        int changed = 0;
        for (ReferencePaper reference : references) {
            MatchConfidenceEvaluator.Assessment assessment = matchConfidenceEvaluator.assessStored(reference);
            if (assessment == null) {
                continue;
            }
            if (Objects.equals(reference.getMatchStatus(), assessment.matchStatus())
                    && Objects.equals(reference.getMatchConfidence(), assessment.matchConfidence())) {
                continue;
            }
            ReferencePaper patch = new ReferencePaper();
            patch.setId(reference.getId());
            patch.setMatchStatus(assessment.matchStatus());
            patch.setMatchConfidence(assessment.matchConfidence());
            patch.setUpdatedAt(LocalDateTime.now());
            patch.setUpdatedBy(userId);
            referencePaperMapper.updateById(patch);
            reference.setMatchStatus(assessment.matchStatus());
            reference.setMatchConfidence(assessment.matchConfidence());
            changed++;
        }
        return changed;
    }

    // ------------------------------------------------------------------ 提示词构建

    private String buildSystemPrompt() {
        return promptTemplates.referenceImportance().replace("{{WEIGHTS}}", weightDescription());
    }

    private String weightDescription() {
        ReferenceAnalysisProperties.Weights weights = properties.getWeights();
        double total = weightTotal(weights);
        if (total <= 0d) {
            total = 1d;
        }
        return "方法与模型 " + percent(weights.getMethodModel(), total)
                + "、研究问题 " + percent(weights.getResearchQuestion(), total)
                + "、引用作用 " + percent(weights.getCitationRole(), total)
                + "、实验 " + percent(weights.getExperiment(), total)
                + "、内容 " + percent(weights.getContent(), total);
    }

    private String buildUserPrompt(CoreContext core, List<ReferencePaper> batch,
                                   int batchNo, int totalBatches) {
        StringBuilder prompt = new StringBuilder();
        prompt.append("【核心论文信息】\n");
        prompt.append("标题：").append(safeText(core.title(), "未提供")).append('\n');
        prompt.append("摘要：").append(safeText(core.abstractText(), "未提供")).append('\n');
        prompt.append("关键词：").append(safeText(core.keywords(), "未提供")).append('\n');
        prompt.append("研究问题：").append(safeText(core.researchProblem(), "未提供")).append('\n');
        prompt.append("研究方法：").append(safeText(core.method(), "未提供")).append('\n');
        prompt.append("实验设计：").append(safeText(core.experimentDesign(), "未提供")).append('\n');
        if (core.dataAndMaterials() != null) {
            prompt.append("数据与材料：").append(core.dataAndMaterials()).append('\n');
        }
        if (!core.hasStructuredSummary()) {
            prompt.append("说明：核心论文暂无已完成的结构化摘要，研究问题/方法/实验设计以“未提供”标注，不得猜测。\n");
        }
        prompt.append("\n【参考文献列表】（第 ").append(batchNo).append('/').append(totalBatches)
                .append(" 批，共 ").append(batch.size()).append(" 条）\n");
        for (ReferencePaper reference : batch) {
            prompt.append("\n---\n");
            prompt.append("referenceId=").append(reference.getId()).append('\n');
            prompt.append("标题：").append(safeText(reference.getTitle(), "未提供")).append('\n');
            prompt.append("作者：").append(authorsText(reference.getAuthors())).append('\n');
            prompt.append("年份：").append(reference.getYear() == null ? "未提供" : reference.getYear())
                    .append("；期刊/会议：").append(safeText(reference.getJournal(), "未提供"))
                    .append("；DOI：").append(safeText(reference.getDoi(), "未提供")).append('\n');
            prompt.append("摘要：")
                    .append(truncate(safeText(reference.getAbstractText(), "未提供"),
                            properties.getRefAbstractChars()))
                    .append('\n');
            List<String> contexts = toStringList(reference.getCitationContext());
            String contextText = contexts.isEmpty()
                    ? "未提供引用上下文"
                    : truncate(String.join(" ", contexts), properties.getCitationContextChars());
            prompt.append("正文引用上下文：").append(contextText).append('\n');
            if ((reference.getTitle() == null || reference.getTitle().isBlank())
                    && reference.getReferenceText() != null && !reference.getReferenceText().isBlank()) {
                prompt.append("参考文献原文：")
                        .append(truncate(reference.getReferenceText(), MAX_REFERENCE_RAW_CHARS))
                        .append('\n');
            }
        }
        prompt.append("\n请为以上全部 ").append(batch.size())
                .append(" 条参考文献逐条输出 JSON，referenceId 必须与输入一致，不要输出清单之外的文献。");
        return prompt.toString();
    }

    private CoreContext buildCoreContext(Paper paper) {
        PaperSummary summary = latestCompletedSummary(paper.getId());
        Map<String, Object> content = summary == null ? null : parseMap(summary.getContent());
        String researchProblem = truncate(fieldText(content, "researchProblem"), MAX_FIELD_CHARS);
        String method = truncate(fieldText(content, "method"), MAX_FIELD_CHARS);
        String experiments = truncate(fieldText(content, "experiments"), MAX_FIELD_CHARS);
        String dataAndMaterials = truncate(fieldText(content, "dataAndMaterials"), 500);
        String experimentDesign = experiments != null ? experiments : dataAndMaterials;
        return new CoreContext(
                paper.getTitle(),
                truncate(paper.getAbstractText(), properties.getCoreAbstractChars()),
                truncate(paper.getKeywords(), 300),
                researchProblem,
                method,
                experimentDesign,
                dataAndMaterials,
                content != null);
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
        return rows.isEmpty() ? null : rows.get(0);
    }

    // ------------------------------------------------------------------ AI 结果解析与落库

    /**
     * 解析并校验模型输出。仅接受本批 referenceId；返回 Map 只包含校验通过的条目。
     */
    Map<Long, Recommendation> parseRecommendations(String raw, List<ReferencePaper> batch) {
        Map<Long, ReferencePaper> batchById = new LinkedHashMap<>();
        for (ReferencePaper reference : batch) {
            batchById.put(reference.getId(), reference);
        }
        Map<String, Object> root = parseMap(raw);
        if (root == null) {
            return Map.of();
        }
        Object rawList = root.get("references");
        if (!(rawList instanceof List<?>)) {
            rawList = root.get("results");
        }
        if (!(rawList instanceof List<?>) && root.containsKey("referenceId")) {
            rawList = List.of(root);
        }
        if (!(rawList instanceof List<?> list)) {
            return Map.of();
        }

        Map<Long, Recommendation> result = new LinkedHashMap<>();
        for (Object element : list) {
            if (!(element instanceof Map<?, ?> item)) {
                continue;
            }
            Long referenceId = longValue(item.get("referenceId"));
            if (referenceId == null || !batchById.containsKey(referenceId) || result.containsKey(referenceId)) {
                continue;
            }
            ReferencePaper reference = batchById.get(referenceId);

            Map<String, Object> dimensions = dimensionScores(item.get("dimensionScores"));
            BigDecimal score = dimensions == null ? null : weightedScore(dimensions);
            Double aiScore = doubleValue(item.get("score"));
            if (score == null && aiScore != null) {
                score = BigDecimal.valueOf(clamp(aiScore)).setScale(2, RoundingMode.HALF_UP);
            }
            if (score == null) {
                continue;
            }

            String level = upper(text(item.get("importanceLevel")));
            if (level == null || !LEVELS.contains(level)) {
                level = deriveLevel(score.doubleValue());
            }
            String citationType = text(item.get("citationType"));
            if (citationType == null || !CITATION_TYPES.contains(citationType)) {
                citationType = DEFAULT_CITATION_TYPE;
            }
            String reason = truncate(text(item.get("reason")), MAX_REASON_CHARS);
            if (reason == null) {
                reason = DEFAULT_REASON;
            }
            String confidence = upper(text(item.get("confidence")));
            if (confidence == null || !CONFIDENCES.contains(confidence)) {
                confidence = MatchConfidenceEvaluator.CONFIDENCE_LOW;
            }
            // 缺少引用上下文时不得猜测，置信度强制 LOW
            if (toStringList(reference.getCitationContext()).isEmpty()) {
                confidence = MatchConfidenceEvaluator.CONFIDENCE_LOW;
            }
            result.put(referenceId, new Recommendation(referenceId, level, score, citationType, reason,
                    confidence, dimensions, aiScore, dimensions != null));
        }
        return result;
    }

    private int persistRecommendations(List<ReferencePaper> batch, Map<Long, Recommendation> recommendations,
                                       EffectiveModelResolver.ResolvedModel model, TaskRecord task, Long userId) {
        int analyzed = 0;
        for (ReferencePaper reference : batch) {
            Recommendation recommendation = recommendations.get(reference.getId());
            if (recommendation == null) {
                continue;
            }
            LocalDateTime now = LocalDateTime.now();
            Map<String, Object> snapshot = new LinkedHashMap<>();
            snapshot.put("taskId", task.getId());
            snapshot.put("modelProfileId", model.profileId());
            snapshot.put("modelName", model.modelName());
            snapshot.put("provider", model.provider());
            snapshot.put("billSource", model.billSource());
            snapshot.put("analyzedAt", now.toString());
            snapshot.put("importanceLevel", recommendation.importanceLevel());
            snapshot.put("importanceScore", recommendation.score());
            snapshot.put("citationType", recommendation.citationType());
            snapshot.put("recommendationConfidence", recommendation.confidence());
            snapshot.put("reason", recommendation.reason());
            snapshot.put("dimensionScores", recommendation.dimensionScores());
            snapshot.put("dimensionWeighted", recommendation.dimensionWeighted());
            snapshot.put("aiScore", recommendation.aiScore());
            snapshot.put("weights", weightsSnapshot());
            snapshot.put("citationContextAvailable",
                    !toStringList(reference.getCitationContext()).isEmpty());
            String snapshotJson = JsonUtils.toJson(snapshot);

            ReferencePaper patch = new ReferencePaper();
            patch.setId(reference.getId());
            patch.setImportanceLevel(recommendation.importanceLevel());
            patch.setImportanceScore(recommendation.score());
            patch.setCitationType(recommendation.citationType());
            patch.setRecommendationReason(recommendation.reason());
            patch.setRecommendationConfidence(recommendation.confidence());
            patch.setAnalysisSnapshot(snapshotJson);
            patch.setUpdatedAt(now);
            patch.setUpdatedBy(userId);
            referencePaperMapper.updateById(patch);

            reference.setImportanceLevel(recommendation.importanceLevel());
            reference.setImportanceScore(recommendation.score());
            reference.setCitationType(recommendation.citationType());
            reference.setRecommendationReason(recommendation.reason());
            reference.setRecommendationConfidence(recommendation.confidence());
            reference.setAnalysisSnapshot(snapshotJson);
            analyzed++;
        }
        return analyzed;
    }

    private Map<String, Object> dimensionScores(Object value) {
        if (!(value instanceof Map<?, ?> raw)) {
            return null;
        }
        Double methodModel = doubleValue(raw.get("methodModel"));
        Double researchQuestion = doubleValue(raw.get("researchQuestion"));
        Double citationRole = doubleValue(raw.get("citationRole"));
        Double experiment = doubleValue(raw.get("experiment"));
        Double content = doubleValue(raw.get("content"));
        if (methodModel == null || researchQuestion == null || citationRole == null
                || experiment == null || content == null) {
            return null;
        }
        Map<String, Object> dimensions = new LinkedHashMap<>();
        dimensions.put("methodModel", methodModel);
        dimensions.put("researchQuestion", researchQuestion);
        dimensions.put("citationRole", citationRole);
        dimensions.put("experiment", experiment);
        dimensions.put("content", content);
        return dimensions;
    }

    private BigDecimal weightedScore(Map<String, Object> dimensions) {
        ReferenceAnalysisProperties.Weights weights = properties.getWeights();
        double w1 = weightValue(weights.getMethodModel());
        double w2 = weightValue(weights.getResearchQuestion());
        double w3 = weightValue(weights.getCitationRole());
        double w4 = weightValue(weights.getExperiment());
        double w5 = weightValue(weights.getContent());
        double total = w1 + w2 + w3 + w4 + w5;
        if (total <= 0d) {
            return null;
        }
        double score = (clamp(numberValue(dimensions.get("methodModel"))) * w1
                + clamp(numberValue(dimensions.get("researchQuestion"))) * w2
                + clamp(numberValue(dimensions.get("citationRole"))) * w3
                + clamp(numberValue(dimensions.get("experiment"))) * w4
                + clamp(numberValue(dimensions.get("content"))) * w5) / total;
        return BigDecimal.valueOf(score).setScale(2, RoundingMode.HALF_UP);
    }

    private Map<String, Object> weightsSnapshot() {
        ReferenceAnalysisProperties.Weights weights = properties.getWeights();
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("methodModel", weights.getMethodModel());
        snapshot.put("researchQuestion", weights.getResearchQuestion());
        snapshot.put("citationRole", weights.getCitationRole());
        snapshot.put("experiment", weights.getExperiment());
        snapshot.put("content", weights.getContent());
        return snapshot;
    }

    private String deriveLevel(double score) {
        if (score >= 80d) {
            return "CORE";
        }
        if (score >= 60d) {
            return "IMPORTANT";
        }
        return "NORMAL";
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
            throw new BusinessException(ResultCode.PARAM_INVALID, "部分引用文献不属于当前核心论文或已删除");
        }
        return uniqueIds;
    }

    private List<ReferencePaper> loadTargets(Long projectId, Long corePaperId, List<Long> selectedIds) {
        LambdaQueryWrapper<ReferencePaper> wrapper = new LambdaQueryWrapper<ReferencePaper>()
                .eq(ReferencePaper::getProjectId, projectId)
                .eq(ReferencePaper::getCorePaperId, corePaperId)
                .eq(ReferencePaper::getDeleted, 0L)
                .orderByAsc(ReferencePaper::getReferenceIndex)
                .orderByAsc(ReferencePaper::getId);
        if (selectedIds != null && !selectedIds.isEmpty()) {
            wrapper.in(ReferencePaper::getId, selectedIds);
        }
        return referencePaperMapper.selectList(wrapper);
    }

    private List<Long> parseSelectedIds(String outputData) {
        Map<String, Object> map = parseMap(outputData);
        if (map == null) {
            return null;
        }
        Object raw = map.get("referenceIds");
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

    private double numberValue(Object value) {
        Double number = doubleValue(value);
        return number == null ? 0d : number;
    }

    private double weightValue(BigDecimal weight) {
        return weight == null ? 0d : Math.max(0d, weight.doubleValue());
    }

    private double weightTotal(ReferenceAnalysisProperties.Weights weights) {
        return weightValue(weights.getMethodModel()) + weightValue(weights.getResearchQuestion())
                + weightValue(weights.getCitationRole()) + weightValue(weights.getExperiment())
                + weightValue(weights.getContent());
    }

    private String percent(BigDecimal weight, double total) {
        double value = weightValue(weight) / total * 100d;
        return BigDecimal.valueOf(value).setScale(1, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString() + "%";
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

    private record CoreContext(String title, String abstractText, String keywords,
                               String researchProblem, String method, String experimentDesign,
                               String dataAndMaterials, boolean hasStructuredSummary) {
    }

    record Recommendation(Long referenceId, String importanceLevel, BigDecimal score,
                          String citationType, String reason, String confidence,
                          Map<String, Object> dimensionScores, Double aiScore, boolean dimensionWeighted) {
    }
}
