package com.researchos.researchrelation;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.researchos.audit.AuditService;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.common.util.JsonUtils;
import com.researchos.crosspaper.dto.CrossPaperDtos.JointReadingEvidence;
import com.researchos.file.StoredFile;
import com.researchos.file.mapper.FileMapper;
import com.researchos.literature.Paper;
import com.researchos.literature.PaperChunk;
import com.researchos.literature.PaperPage;
import com.researchos.literature.PaperService;
import com.researchos.literature.extraction.PaperBasicExtraction;
import com.researchos.literature.extraction.PaperBasicExtractionItem;
import com.researchos.literature.extraction.mapper.PaperBasicExtractionItemMapper;
import com.researchos.literature.extraction.mapper.PaperBasicExtractionMapper;
import com.researchos.literature.mapper.PaperChunkMapper;
import com.researchos.literature.mapper.PaperMapper;
import com.researchos.literature.mapper.PaperPageMapper;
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
import com.researchos.researchrelation.dto.MainlineRelatedNodeResponse;
import com.researchos.researchrelation.dto.MainlineRelatedPaperItem;
import com.researchos.researchrelation.dto.ResearchRelationAnalysisResponse;
import com.researchos.researchrelation.dto.ResearchRelationAnalyzeRequest;
import com.researchos.researchrelation.dto.ResearchRelationConfirmRequest;
import com.researchos.researchrelation.dto.ResearchRelationItemResponse;
import com.researchos.researchrelation.dto.ResearchRelationJointPaper;
import com.researchos.researchrelation.dto.ResearchRelationJointReadingResponse;
import com.researchos.researchrelation.dto.ResearchRelationJointRelation;
import com.researchos.researchrelation.dto.ReportResearchRelation;
import com.researchos.researchrelation.mapper.PaperRelationAnalysisMapper;
import com.researchos.researchrelation.mapper.PaperResearchRelationMapper;
import com.researchos.task.TaskRecord;
import com.researchos.task.TaskService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 核心论文 ↔ 已纳入关联论文的重要研究关系分析（第 3 步）。
 *
 * 范围与机制：
 * 1. 只分析当前核心论文与已纳入并完成基础提取的关联论文，不自动做关联论文之间的两两分析；
 * 2. 识别 6 类正向研究关系（方法继承/改进/组合/替换/应用扩展/问题延伸），保存双方对应对象、说明、
 *    双方原文证据与页码、置信度、证据状态与用户确认状态；
 * 3. 结果独立保存并按版本保留；打开时优先读取已保存结果，不重复调用 AI；
 * 4. 核心论文研究主线或关联论文基础提取内容变化后，标记已有关系“可能过期”，不静默覆盖旧结果；
 * 5. 通过输入指纹与过期标记识别输入变化；手动重新分析生成新版本。
 */
@Service
public class ResearchRelationService {

    private static final Logger log = LoggerFactory.getLogger(ResearchRelationService.class);

    public static final String TASK_TYPE = "RESEARCH_RELATION";
    private static final String BUSINESS_TYPE = "RESEARCH_RELATION";
    private static final int MAX_CONTEXT_CHARS_PER_PAPER = 9000;
    private static final int MAX_CHUNKS = 50;
    private static final int MAX_SUMMARY_CHARS = 2000;
    private static final int MAX_ERROR_CHARS = 1000;

    private static final String STATUS_RELATION_FOUND = "RELATION_FOUND";
    private static final String STATUS_NO_RELATION = "NO_RELATION";
    private static final String STATUS_UNCERTAIN = "UNCERTAIN";
    private static final String STATUS_FAILED = "FAILED";

    private static final String EVIDENCE_SUPPORTED = "SUPPORTED";
    private static final String EVIDENCE_INSUFFICIENT = "INSUFFICIENT";
    private static final String CONFIRM_PENDING = "PENDING";
    private static final String CONFIRM_CONFIRMED = "CONFIRMED";
    private static final String CONFIRM_REJECTED = "REJECTED";

    private static final Map<String, String> RELATION_LABELS = new LinkedHashMap<>();

    static {
        RELATION_LABELS.put("INHERIT", "方法继承/直接沿用");
        RELATION_LABELS.put("IMPROVE", "方法改进");
        RELATION_LABELS.put("COMBINE", "方法组合");
        RELATION_LABELS.put("REPLACE", "方法替换");
        RELATION_LABELS.put("APPLICATION_EXTENSION", "应用扩展");
        RELATION_LABELS.put("PROBLEM_EXTENSION", "问题延伸");
    }

    private static final Set<String> JUDGEMENTS = Set.of("RELATED", "NO_RELATION", "UNCERTAIN");
    private static final Set<String> CONFIDENCES = Set.of("HIGH", "MEDIUM", "LOW");

    private final PaperMapper paperMapper;
    private final FileMapper fileMapper;
    private final PaperChunkMapper paperChunkMapper;
    private final PaperPageMapper paperPageMapper;
    private final PaperService paperService;
    private final PaperMainlineMapper paperMainlineMapper;
    private final PaperMainlineNodeMapper paperMainlineNodeMapper;
    private final PaperBasicExtractionMapper basicExtractionMapper;
    private final PaperBasicExtractionItemMapper basicExtractionItemMapper;
    private final PaperRelationAnalysisMapper analysisMapper;
    private final PaperResearchRelationMapper relationMapper;
    private final ReferencePaperMapper referencePaperMapper;
    private final TaskService taskService;
    private final EffectiveModelResolver modelResolver;
    private final PromptTemplates promptTemplates;
    private final QuotaService quotaService;
    private final AuditService auditService;

    public ResearchRelationService(PaperMapper paperMapper, FileMapper fileMapper,
                                   PaperChunkMapper paperChunkMapper,
                                   PaperPageMapper paperPageMapper, PaperService paperService,
                                   PaperMainlineMapper paperMainlineMapper,
                                   PaperMainlineNodeMapper paperMainlineNodeMapper,
                                   PaperBasicExtractionMapper basicExtractionMapper,
                                   PaperBasicExtractionItemMapper basicExtractionItemMapper,
                                   PaperRelationAnalysisMapper analysisMapper,
                                   PaperResearchRelationMapper relationMapper,
                                   ReferencePaperMapper referencePaperMapper,
                                   TaskService taskService, EffectiveModelResolver modelResolver,
                                   PromptTemplates promptTemplates, QuotaService quotaService,
                                   AuditService auditService) {
        this.paperMapper = paperMapper;
        this.fileMapper = fileMapper;
        this.paperChunkMapper = paperChunkMapper;
        this.paperPageMapper = paperPageMapper;
        this.paperService = paperService;
        this.paperMainlineMapper = paperMainlineMapper;
        this.paperMainlineNodeMapper = paperMainlineNodeMapper;
        this.basicExtractionMapper = basicExtractionMapper;
        this.basicExtractionItemMapper = basicExtractionItemMapper;
        this.analysisMapper = analysisMapper;
        this.relationMapper = relationMapper;
        this.referencePaperMapper = referencePaperMapper;
        this.taskService = taskService;
        this.modelResolver = modelResolver;
        this.promptTemplates = promptTemplates;
        this.quotaService = quotaService;
        this.auditService = auditService;
    }

    // ------------------------------------------------------------------ 自动触发与过期标记

    /**
     * 基础研究信息提取已生成新版本时调用：先标记相关已有分析可能过期，再为尚无分析的核心论文触发自动分析。
     */
    public void onBasicExtractionPersisted(Long projectId, Long paperId, Long userId) {
        if (projectId == null || paperId == null) {
            return;
        }
        markStaleByPaper(projectId, paperId, userId, "论文基础研究信息提取内容已更新，可能需要重新分析研究关系");
        ensureForIncludedRelatedPaper(projectId, paperId, userId);
    }

    /**
     * 对以该论文为关联论文（已确认纳入）的核心论文，若尚无任何分析记录且基础提取已完成，自动创建研究关系分析任务。
     */
    public void ensureForIncludedRelatedPaper(Long projectId, Long relatedPaperId, Long userId) {
        if (projectId == null || relatedPaperId == null) {
            return;
        }
        List<ReferencePaper> refs = referencePaperMapper.selectList(new LambdaQueryWrapper<ReferencePaper>()
                .eq(ReferencePaper::getProjectId, projectId)
                .eq(ReferencePaper::getIncludedPaperId, relatedPaperId)
                .eq(ReferencePaper::getIncludedStatus, "INCLUDED")
                .eq(ReferencePaper::getDeleted, 0L));
        if (refs == null || refs.isEmpty()) {
            return;
        }
        PaperBasicExtraction relatedExtraction = latestExtraction(projectId, relatedPaperId);
        if (relatedExtraction == null || !isUsableExtraction(relatedExtraction)) {
            return;
        }
        Paper relatedPaper = paperMapper.selectById(relatedPaperId);
        if (relatedPaper == null || isDeleted(relatedPaper) || !"COMPLETED".equals(relatedPaper.getParseStatus())) {
            return;
        }
        Map<Long, Long> coreToReference = new LinkedHashMap<>();
        for (ReferencePaper ref : refs) {
            if (ref.getCorePaperId() != null && !Objects.equals(ref.getCorePaperId(), relatedPaperId)) {
                coreToReference.putIfAbsent(ref.getCorePaperId(), ref.getId());
            }
        }
        for (Map.Entry<Long, Long> entry : coreToReference.entrySet()) {
            Long corePaperId = entry.getKey();
            PaperRelationAnalysis latest = findLatest(projectId, corePaperId, relatedPaperId);
            if (latest != null) {
                // 已有分析记录（无论有效还是已过期/失败），不自动重复调用模型；由用户按需重新分析
                continue;
            }
            Paper corePaper = paperMapper.selectById(corePaperId);
            if (corePaper == null || isDeleted(corePaper) || !"COMPLETED".equals(corePaper.getParseStatus())) {
                continue;
            }
            try {
                Long modelProfileId = modelResolver.resolveProfileId(userId, null, projectId, null);
                taskService.createResearchRelationTask(projectId, userId, corePaperId, relatedPaperId,
                        entry.getValue(), modelProfileId);
                log.info("自动触发研究关系分析 projectId={} corePaperId={} relatedPaperId={}",
                        projectId, corePaperId, relatedPaperId);
            } catch (RuntimeException ex) {
                log.warn("自动创建研究关系分析任务失败 projectId={} core={} related={} error={}",
                        projectId, corePaperId, relatedPaperId, safeMessage(ex));
            }
        }
    }

    /** 某篇论文（作为核心或关联论文）的研究主线或基础提取变化时，标记相关分析可能过期。 */
    public void markStaleByPaper(Long projectId, Long paperId, Long userId, String reason) {
        if (projectId == null || paperId == null) {
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        String safeReason = truncate(reason == null ? "输入内容已变化，可能需要重新分析" : reason, 500);
        analysisMapper.update(null, new UpdateWrapper<PaperRelationAnalysis>()
                .eq("project_id", projectId)
                .eq("deleted", 0L)
                .eq("stale", 0)
                .and(w -> w.eq("core_paper_id", paperId).or().eq("related_paper_id", paperId))
                .set("stale", 1)
                .set("stale_reason", safeReason)
                .set("stale_at", now)
                .set("updated_at", now)
                .set("updated_by", userId));
    }

    /** 核心论文研究主线变化时调用：标记以它为核心论文的已有分析可能过期。 */
    public void markStaleForCorePaper(Long projectId, Long corePaperId, Long userId, String reason) {
        if (projectId == null || corePaperId == null) {
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        String safeReason = truncate(reason == null ? "核心论文研究主线已更新，可能需要重新分析" : reason, 500);
        analysisMapper.update(null, new UpdateWrapper<PaperRelationAnalysis>()
                .eq("project_id", projectId)
                .eq("core_paper_id", corePaperId)
                .eq("deleted", 0L)
                .eq("stale", 0)
                .set("stale", 1)
                .set("stale_reason", safeReason)
                .set("stale_at", now)
                .set("updated_at", now)
                .set("updated_by", userId));
        log.info("核心论文研究主线变化，已标记关系分析可能过期 projectId={} corePaperId={}",
                projectId, corePaperId);
    }

    // ------------------------------------------------------------------ 手动请求与查询

    /** 手动发起（或重新发起）当前核心论文与关联论文的重要研究关系分析。 */
    public List<TaskRecord> requestAnalysis(Long projectId, ResearchRelationAnalyzeRequest request,
                                            Long userId, String roleCode) {
        if (request == null || request.corePaperId() == null) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "缺少核心论文 ID");
        }
        Long corePaperId = request.corePaperId();
        paperService.requireAccessibleInProject(projectId, corePaperId, userId, roleCode);
        List<Long> relatedIds = new ArrayList<>();
        if (request.relatedPaperIds() != null && !request.relatedPaperIds().isEmpty()) {
            Set<Long> unique = new LinkedHashSet<>();
            for (Long relatedId : request.relatedPaperIds()) {
                if (relatedId != null && !Objects.equals(relatedId, corePaperId)) {
                    unique.add(relatedId);
                }
            }
            for (Long relatedId : unique) {
                paperService.requireAccessibleInProject(projectId, relatedId, userId, roleCode);
                PaperBasicExtraction extraction = latestExtraction(projectId, relatedId);
                if (extraction == null || !isUsableExtraction(extraction)) {
                    throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                            "关联论文尚未完成基础研究信息提取，不能分析研究关系");
                }
                relatedIds.add(relatedId);
            }
        } else {
            relatedIds = loadIncludedRelatedPaperIds(projectId, corePaperId);
        }
        if (relatedIds.isEmpty()) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                    "当前核心论文还没有已完成基础提取的已纳入关联论文，请先确认纳入并完成基础提取");
        }
        Long modelProfileId = modelResolver.resolveProfileId(userId, null, projectId, null);
        List<TaskRecord> tasks = new ArrayList<>();
        for (Long relatedId : relatedIds) {
            Long referenceId = findSourceReferenceId(projectId, corePaperId, relatedId);
            tasks.add(taskService.createResearchRelationTask(projectId, userId, corePaperId, relatedId,
                    referenceId, modelProfileId));
        }
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("corePaperId", corePaperId);
        detail.put("relatedCount", relatedIds.size());
        detail.put("taskIds", tasks.stream().map(TaskRecord::getId).toList());
        auditService.record(userId, "RESEARCH_RELATION_REQUEST", "PAPER", corePaperId, detail);
        log.info("研究关系分析任务已请求 projectId={} corePaperId={} relatedCount={}",
                projectId, corePaperId, relatedIds.size());
        return tasks;
    }

    /** 列出当前核心论文与各关联论文的最新研究关系分析（含过期检测），不调用 AI。 */
    public List<ResearchRelationAnalysisResponse> listForCore(Long projectId, Long corePaperId,
                                                              Long userId, String roleCode) {
        paperService.requireAccessibleInProject(projectId, corePaperId, userId, roleCode);
        List<PaperRelationAnalysis> rows = analysisMapper.selectList(
                new LambdaQueryWrapper<PaperRelationAnalysis>()
                        .eq(PaperRelationAnalysis::getProjectId, projectId)
                        .eq(PaperRelationAnalysis::getCorePaperId, corePaperId)
                        .eq(PaperRelationAnalysis::getDeleted, 0L)
                        .orderByDesc(PaperRelationAnalysis::getRelationVersion)
                        .orderByDesc(PaperRelationAnalysis::getId));
        Map<Long, PaperRelationAnalysis> latestByRelated = new LinkedHashMap<>();
        if (rows != null) {
            for (PaperRelationAnalysis row : rows) {
                if (row.getRelatedPaperId() != null) {
                    latestByRelated.putIfAbsent(row.getRelatedPaperId(), row);
                }
            }
        }
        List<ResearchRelationAnalysisResponse> responses = new ArrayList<>();
        for (PaperRelationAnalysis analysis : latestByRelated.values()) {
            refreshStale(analysis);
            responses.add(toResponse(analysis));
        }
        return responses;
    }

    /** 查询当前核心论文与指定关联论文的最新分析结果（优先读取已保存结果，不调用 AI）。 */
    public ResearchRelationAnalysisResponse getPair(Long projectId, Long corePaperId, Long relatedPaperId,
                                                    Long userId, String roleCode) {
        Paper corePaper = paperService.requireAccessibleInProject(projectId, corePaperId, userId, roleCode);
        Paper relatedPaper = paperService.requireAccessibleInProject(projectId, relatedPaperId, userId, roleCode);
        PaperRelationAnalysis latest = findLatest(projectId, corePaperId, relatedPaperId);
        if (latest == null) {
            return new ResearchRelationAnalysisResponse(null, projectId, corePaperId, relatedPaperId,
                    corePaper.getTitle(), relatedPaper.getTitle(), null, "NOT_ANALYZED", null, null,
                    false, null, null, null, null, null, null, null, null, List.of());
        }
        refreshStale(latest);
        return toResponse(latest);
    }

    /**
     * 研究主线方法节点关联入口：只聚合有效研究关系（非过期、双方证据充分、未被驳回、已关联到当前主线的 METHOD 节点），
     * 按方法节点分组、节点下按相关度（置信度 + 关系数量）排序返回关联论文，供画布标识与右侧详情使用。
     */
    public List<MainlineRelatedNodeResponse> listByMainlineNode(Long projectId, Long corePaperId,
                                                                Long userId, String roleCode) {
        paperService.requireAccessibleInProject(projectId, corePaperId, userId, roleCode);
        PaperMainline mainline = latestMainline(projectId, corePaperId);
        if (mainline == null) {
            return List.of();
        }
        List<PaperMainlineNode> nodes = paperMainlineNodeMapper.selectList(
                new LambdaQueryWrapper<PaperMainlineNode>()
                        .eq(PaperMainlineNode::getMainlineId, mainline.getId())
                        .eq(PaperMainlineNode::getDeleted, 0L)
                        .orderByAsc(PaperMainlineNode::getSortOrder)
                        .orderByAsc(PaperMainlineNode::getId));
        if (nodes == null || nodes.isEmpty()) {
            return List.of();
        }
        Map<Long, PaperMainlineNode> nodeMap = new LinkedHashMap<>();
        for (PaperMainlineNode node : nodes) {
            if ("METHOD".equalsIgnoreCase(node.getStage())) {
                nodeMap.put(node.getId(), node);
            }
        }
        if (nodeMap.isEmpty()) {
            return List.of();
        }
        List<PaperRelationAnalysis> rows = analysisMapper.selectList(
                new LambdaQueryWrapper<PaperRelationAnalysis>()
                        .eq(PaperRelationAnalysis::getProjectId, projectId)
                        .eq(PaperRelationAnalysis::getCorePaperId, corePaperId)
                        .eq(PaperRelationAnalysis::getDeleted, 0L)
                        .orderByDesc(PaperRelationAnalysis::getRelationVersion)
                        .orderByDesc(PaperRelationAnalysis::getId));
        Map<Long, PaperRelationAnalysis> latestByRelated = new LinkedHashMap<>();
        if (rows != null) {
            for (PaperRelationAnalysis row : rows) {
                if (row.getRelatedPaperId() != null) {
                    latestByRelated.putIfAbsent(row.getRelatedPaperId(), row);
                }
            }
        }
        // nodeId -> relatedPaperId -> 有效关系
        Map<Long, Map<Long, List<PaperResearchRelation>>> grouped = new LinkedHashMap<>();
        for (PaperRelationAnalysis analysis : latestByRelated.values()) {
            if (!STATUS_RELATION_FOUND.equals(analysis.getStatus())) {
                continue;
            }
            refreshStale(analysis);
            if (analysis.getStale() != null && analysis.getStale() == 1) {
                // 已过期结果不得作为节点关联展示
                continue;
            }
            if (!Objects.equals(analysis.getCoreMainlineId(), mainline.getId())) {
                continue;
            }
            List<PaperResearchRelation> relations = relationMapper.selectList(
                    new LambdaQueryWrapper<PaperResearchRelation>()
                            .eq(PaperResearchRelation::getAnalysisId, analysis.getId())
                            .eq(PaperResearchRelation::getDeleted, 0L)
                            .orderByAsc(PaperResearchRelation::getSortOrder)
                            .orderByAsc(PaperResearchRelation::getId));
            if (relations == null) {
                continue;
            }
            for (PaperResearchRelation relation : relations) {
                if (relation.getCoreMainlineNodeId() == null
                        || !nodeMap.containsKey(relation.getCoreMainlineNodeId())) {
                    continue;
                }
                if (!EVIDENCE_SUPPORTED.equals(relation.getEvidenceStatus())
                        || CONFIRM_REJECTED.equals(relation.getConfirmStatus())) {
                    continue;
                }
                grouped.computeIfAbsent(relation.getCoreMainlineNodeId(), key -> new LinkedHashMap<>())
                        .computeIfAbsent(relation.getRelatedPaperId(), key -> new ArrayList<>())
                        .add(relation);
            }
        }
        List<MainlineRelatedNodeResponse> responses = new ArrayList<>();
        for (PaperMainlineNode node : nodes) {
            if (!"METHOD".equalsIgnoreCase(node.getStage())) {
                continue;
            }
            Map<Long, List<PaperResearchRelation>> byRelated = grouped.get(node.getId());
            if (byRelated == null || byRelated.isEmpty()) {
                continue;
            }
            List<MainlineRelatedPaperItem> papers = new ArrayList<>();
            for (Map.Entry<Long, List<PaperResearchRelation>> entry : byRelated.entrySet()) {
                Long relatedPaperId = entry.getKey();
                List<PaperResearchRelation> relations = entry.getValue();
                relations.sort((left, right) -> {
                    int confidenceDiff = confidenceRank(right.getConfidence()) - confidenceRank(left.getConfidence());
                    if (confidenceDiff != 0) {
                        return confidenceDiff;
                    }
                    int confirmDiff = confirmRank(left.getConfirmStatus()) - confirmRank(right.getConfirmStatus());
                    if (confirmDiff != 0) {
                        return confirmDiff;
                    }
                    return Long.compare(left.getId() == null ? 0L : left.getId(),
                            right.getId() == null ? 0L : right.getId());
                });
                PaperResearchRelation primary = relations.get(0);
                Paper relatedPaper = paperMapper.selectById(relatedPaperId);
                if (relatedPaper == null || isDeleted(relatedPaper)) {
                    continue;
                }
                String maxConfidence = relations.stream()
                        .map(PaperResearchRelation::getConfidence)
                        .max((left, right) -> Integer.compare(confidenceRank(left), confidenceRank(right)))
                        .orElse("LOW");
                boolean hasPending = relations.stream()
                        .anyMatch(item -> CONFIRM_PENDING.equals(item.getConfirmStatus()));
                String summary = primary.getExplanation();
                if (summary == null || summary.isBlank()) {
                    summary = firstNonBlank(primary.getRelatedObject(), primary.getCoreObject());
                }
                List<ResearchRelationItemResponse> items = new ArrayList<>();
                for (PaperResearchRelation relation : relations) {
                    items.add(toItemResponse(relation));
                }
                papers.add(new MainlineRelatedPaperItem(relatedPaperId, relatedPaper.getTitle(),
                        relatedPaper.getPublicationYear(), primary.getRelationType(), primary.getRelationLabel(),
                        truncate(summary, 220), maxConfidence, hasPending, relations.size(), items));
            }
            papers.sort((left, right) -> {
                int confidenceDiff = confidenceRank(right.maxConfidence()) - confidenceRank(left.maxConfidence());
                if (confidenceDiff != 0) {
                    return confidenceDiff;
                }
                int countDiff = right.relationCount() - left.relationCount();
                if (countDiff != 0) {
                    return countDiff;
                }
                return Long.compare(left.relatedPaperId() == null ? 0L : left.relatedPaperId(),
                        right.relatedPaperId() == null ? 0L : right.relatedPaperId());
            });
            if (!papers.isEmpty()) {
                responses.add(new MainlineRelatedNodeResponse(mainline.getId(), node.getId(), node.getTitle(),
                        node.getStage(), papers));
            }
        }
        return responses;
    }

    /**
     * 基于已保存研究关系的联合阅读数据：只读取保存结果，不重新调用 AI。
     * 只返回非过期、双方证据充分、未被驳回且绑定当前主线 METHOD 节点的关系。
     */
    public ResearchRelationJointReadingResponse jointReading(Long projectId, Long corePaperId,
                                                              List<Long> relatedPaperIds, Long mainlineNodeId,
                                                              Long userId, String roleCode) {
        Paper corePaper = paperService.requireAccessibleInProject(projectId, corePaperId, userId, roleCode);
        PaperMainline mainline = latestMainline(projectId, corePaperId);
        if (mainline == null) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                    "核心论文尚无研究主线，暂不支持研究关系联合阅读");
        }
        List<PaperMainlineNode> nodes = paperMainlineNodeMapper.selectList(
                new LambdaQueryWrapper<PaperMainlineNode>()
                        .eq(PaperMainlineNode::getMainlineId, mainline.getId())
                        .eq(PaperMainlineNode::getDeleted, 0L)
                        .orderByAsc(PaperMainlineNode::getSortOrder)
                        .orderByAsc(PaperMainlineNode::getId));
        Map<Long, PaperMainlineNode> methodNodes = new LinkedHashMap<>();
        if (nodes != null) {
            for (PaperMainlineNode node : nodes) {
                if ("METHOD".equalsIgnoreCase(node.getStage()) && node.getId() != null) {
                    methodNodes.put(node.getId(), node);
                }
            }
        }
        if (mainlineNodeId != null && !methodNodes.containsKey(mainlineNodeId)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "研究方法节点不存在或已不在当前研究主线中");
        }
        LinkedHashSet<Long> requested = new LinkedHashSet<>();
        if (relatedPaperIds != null) {
            for (Long id : relatedPaperIds) {
                if (id != null && id > 0 && !id.equals(corePaperId)) {
                    requested.add(id);
                }
            }
        }
        List<PaperRelationAnalysis> rows = analysisMapper.selectList(
                new LambdaQueryWrapper<PaperRelationAnalysis>()
                        .eq(PaperRelationAnalysis::getProjectId, projectId)
                        .eq(PaperRelationAnalysis::getCorePaperId, corePaperId)
                        .eq(PaperRelationAnalysis::getDeleted, 0L)
                        .orderByDesc(PaperRelationAnalysis::getRelationVersion)
                        .orderByDesc(PaperRelationAnalysis::getId));
        Map<Long, PaperRelationAnalysis> latestByRelated = new LinkedHashMap<>();
        if (rows != null) {
            for (PaperRelationAnalysis row : rows) {
                if (row.getRelatedPaperId() != null) {
                    latestByRelated.putIfAbsent(row.getRelatedPaperId(), row);
                }
            }
        }
        List<Long> targetIds = new ArrayList<>();
        if (!requested.isEmpty()) {
            for (Long id : requested) {
                paperService.requireAccessibleInProject(projectId, id, userId, roleCode);
                targetIds.add(id);
            }
        } else {
            targetIds.addAll(latestByRelated.keySet());
        }
        Map<Long, List<PaperResearchRelation>> validByRelated = new LinkedHashMap<>();
        for (Long relatedId : targetIds) {
            PaperRelationAnalysis analysis = latestByRelated.get(relatedId);
            if (analysis == null || !STATUS_RELATION_FOUND.equals(analysis.getStatus())) {
                continue;
            }
            refreshStale(analysis);
            if (analysis.getStale() != null && analysis.getStale() == 1) {
                continue;
            }
            if (!Objects.equals(analysis.getCoreMainlineId(), mainline.getId())) {
                continue;
            }
            List<PaperResearchRelation> relations = relationMapper.selectList(
                    new LambdaQueryWrapper<PaperResearchRelation>()
                            .eq(PaperResearchRelation::getAnalysisId, analysis.getId())
                            .eq(PaperResearchRelation::getDeleted, 0L)
                            .orderByAsc(PaperResearchRelation::getSortOrder)
                            .orderByAsc(PaperResearchRelation::getId));
            if (relations == null) {
                continue;
            }
            List<PaperResearchRelation> valid = new ArrayList<>();
            for (PaperResearchRelation relation : relations) {
                if (relation.getCoreMainlineNodeId() == null
                        || !methodNodes.containsKey(relation.getCoreMainlineNodeId())) {
                    continue;
                }
                if (mainlineNodeId != null && !mainlineNodeId.equals(relation.getCoreMainlineNodeId())) {
                    continue;
                }
                if (!EVIDENCE_SUPPORTED.equals(relation.getEvidenceStatus())
                        || CONFIRM_REJECTED.equals(relation.getConfirmStatus())) {
                    continue;
                }
                valid.add(relation);
            }
            valid.sort((left, right) -> {
                int confidenceDiff = confidenceRank(right.getConfidence()) - confidenceRank(left.getConfidence());
                if (confidenceDiff != 0) {
                    return confidenceDiff;
                }
                int confirmDiff = confirmRank(left.getConfirmStatus()) - confirmRank(right.getConfirmStatus());
                if (confirmDiff != 0) {
                    return confirmDiff;
                }
                return Long.compare(left.getId() == null ? 0L : left.getId(),
                        right.getId() == null ? 0L : right.getId());
            });
            if (!valid.isEmpty()) {
                validByRelated.put(relatedId, valid);
            }
        }
        if (validByRelated.isEmpty()) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                    "所选论文暂无已保存的有效研究关系，请返回关联入口重新分析或确认");
        }
        Long resolvedNodeId = mainlineNodeId;
        if (resolvedNodeId == null) {
            for (List<PaperResearchRelation> list : validByRelated.values()) {
                if (!list.isEmpty()) {
                    resolvedNodeId = list.get(0).getCoreMainlineNodeId();
                    break;
                }
            }
        }
        PaperMainlineNode resolvedNode = resolvedNodeId == null ? null : methodNodes.get(resolvedNodeId);
        String nodeTitle = resolvedNode == null ? null : resolvedNode.getTitle();
        List<PaperResearchRelation> allRelations = new ArrayList<>();
        for (List<PaperResearchRelation> list : validByRelated.values()) {
            allRelations.addAll(list);
        }
        List<ResearchRelationJointPaper> papers = new ArrayList<>();
        papers.add(toJointPaper(corePaper, "CORE", methodNodes, allRelations, true));
        List<ResearchRelationJointRelation> relationResponses = new ArrayList<>();
        for (Map.Entry<Long, List<PaperResearchRelation>> entry : validByRelated.entrySet()) {
            Paper relatedPaper = paperMapper.selectById(entry.getKey());
            if (relatedPaper == null || isDeleted(relatedPaper)) {
                continue;
            }
            papers.add(toJointPaper(relatedPaper, "RELATED", methodNodes, entry.getValue(), false));
            for (PaperResearchRelation relation : entry.getValue()) {
                PaperMainlineNode relationNode = methodNodes.get(relation.getCoreMainlineNodeId());
                relationResponses.add(new ResearchRelationJointRelation(
                        relation.getId(), relation.getRelatedPaperId(), relation.getCoreMainlineNodeId(),
                        relationNode == null ? null : relationNode.getTitle(),
                        relation.getRelationType(), relation.getRelationLabel(),
                        relation.getCoreObject(), relation.getRelatedObject(), relation.getExplanation(),
                        relation.getCoreEvidence(), relation.getCorePage(),
                        relation.getRelatedEvidence(), relation.getRelatedPage(),
                        relation.getConfidence(), relation.getEvidenceStatus(), relation.getConfirmStatus()));
            }
        }
        if (relationResponses.isEmpty() || papers.size() < 2) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                    "所选论文暂无已保存的有效研究关系，请返回关联入口重新分析或确认");
        }
        return new ResearchRelationJointReadingResponse(projectId, corePaperId, corePaper.getTitle(),
                mainline.getId(), resolvedNodeId, nodeTitle, papers, relationResponses);
    }

    /**
     * 多篇分析报告复用：收集所选论文之间已保存的有效研究关系。
     * 只返回最新分析中未过期、双方证据充分、未被驳回且对应核心论文当前主线的关系。
     */
    public List<ReportResearchRelation> listEffectiveRelationsForReport(Long projectId, List<Long> paperIds) {
        if (projectId == null || paperIds == null || paperIds.size() < 2) {
            return List.of();
        }
        LinkedHashSet<Long> idSet = new LinkedHashSet<>();
        for (Long id : paperIds) {
            if (id != null && id > 0) {
                idSet.add(id);
            }
        }
        if (idSet.size() < 2) {
            return List.of();
        }
        List<PaperRelationAnalysis> rows = analysisMapper.selectList(
                new LambdaQueryWrapper<PaperRelationAnalysis>()
                        .eq(PaperRelationAnalysis::getProjectId, projectId)
                        .eq(PaperRelationAnalysis::getDeleted, 0L)
                        .in(PaperRelationAnalysis::getCorePaperId, idSet)
                        .in(PaperRelationAnalysis::getRelatedPaperId, idSet)
                        .orderByDesc(PaperRelationAnalysis::getRelationVersion)
                        .orderByDesc(PaperRelationAnalysis::getId));
        if (rows == null || rows.isEmpty()) {
            return List.of();
        }
        Map<String, PaperRelationAnalysis> latestByPair = new LinkedHashMap<>();
        for (PaperRelationAnalysis row : rows) {
            if (row.getCorePaperId() == null || row.getRelatedPaperId() == null
                    || Objects.equals(row.getCorePaperId(), row.getRelatedPaperId())) {
                continue;
            }
            latestByPair.putIfAbsent(row.getCorePaperId() + "|" + row.getRelatedPaperId(), row);
        }
        Map<Long, Paper> paperCache = new LinkedHashMap<>();
        Map<Long, PaperMainline> mainlineCache = new LinkedHashMap<>();
        Map<Long, Map<Long, PaperMainlineNode>> nodeCache = new LinkedHashMap<>();
        List<ReportResearchRelation> result = new ArrayList<>();
        for (PaperRelationAnalysis analysis : latestByPair.values()) {
            if (!STATUS_RELATION_FOUND.equals(analysis.getStatus())) {
                continue;
            }
            refreshStale(analysis);
            if (analysis.getStale() != null && analysis.getStale() == 1) {
                continue;
            }
            Long coreId = analysis.getCorePaperId();
            Long relatedId = analysis.getRelatedPaperId();
            PaperMainline mainline = mainlineCache.computeIfAbsent(coreId,
                    key -> latestMainline(projectId, key));
            if (mainline == null || !Objects.equals(analysis.getCoreMainlineId(), mainline.getId())) {
                continue;
            }
            Map<Long, PaperMainlineNode> methodNodes = nodeCache.computeIfAbsent(coreId, key -> {
                Map<Long, PaperMainlineNode> map = new LinkedHashMap<>();
                List<PaperMainlineNode> nodes = paperMainlineNodeMapper.selectList(
                        new LambdaQueryWrapper<PaperMainlineNode>()
                                .eq(PaperMainlineNode::getMainlineId, mainline.getId())
                                .eq(PaperMainlineNode::getDeleted, 0L));
                if (nodes != null) {
                    for (PaperMainlineNode node : nodes) {
                        if ("METHOD".equalsIgnoreCase(node.getStage()) && node.getId() != null) {
                            map.put(node.getId(), node);
                        }
                    }
                }
                return map;
            });
            Paper corePaper = paperCache.computeIfAbsent(coreId, key -> paperMapper.selectById(key));
            Paper relatedPaper = paperCache.computeIfAbsent(relatedId, key -> paperMapper.selectById(key));
            if (corePaper == null || isDeleted(corePaper) || relatedPaper == null || isDeleted(relatedPaper)) {
                continue;
            }
            List<PaperResearchRelation> relations = relationMapper.selectList(
                    new LambdaQueryWrapper<PaperResearchRelation>()
                            .eq(PaperResearchRelation::getAnalysisId, analysis.getId())
                            .eq(PaperResearchRelation::getDeleted, 0L)
                            .orderByAsc(PaperResearchRelation::getSortOrder)
                            .orderByAsc(PaperResearchRelation::getId));
            if (relations == null || relations.isEmpty()) {
                continue;
            }
            relations.sort((left, right) -> {
                int confidenceDiff = confidenceRank(right.getConfidence()) - confidenceRank(left.getConfidence());
                if (confidenceDiff != 0) {
                    return confidenceDiff;
                }
                int confirmDiff = confirmRank(left.getConfirmStatus()) - confirmRank(right.getConfirmStatus());
                if (confirmDiff != 0) {
                    return confirmDiff;
                }
                return Long.compare(left.getId() == null ? 0L : left.getId(),
                        right.getId() == null ? 0L : right.getId());
            });
            for (PaperResearchRelation relation : relations) {
                if (!EVIDENCE_SUPPORTED.equals(relation.getEvidenceStatus())
                        || CONFIRM_REJECTED.equals(relation.getConfirmStatus())) {
                    continue;
                }
                PaperMainlineNode node = relation.getCoreMainlineNodeId() == null
                        ? null : methodNodes.get(relation.getCoreMainlineNodeId());
                result.add(new ReportResearchRelation(coreId, corePaper.getTitle(),
                        relatedId, relatedPaper.getTitle(),
                        relation.getCoreMainlineNodeId(), node == null ? null : node.getTitle(),
                        relation.getRelationType(), relation.getRelationLabel(),
                        relation.getCoreObject(), relation.getRelatedObject(), relation.getExplanation(),
                        relation.getCoreEvidence(), relation.getCorePage(),
                        relation.getRelatedEvidence(), relation.getRelatedPage(),
                        relation.getConfidence(), relation.getConfirmStatus()));
            }
        }
        return result;
    }

    private ResearchRelationJointPaper toJointPaper(Paper paper, String role,
                                                    Map<Long, PaperMainlineNode> methodNodes,
                                                    List<PaperResearchRelation> relations, boolean coreSide) {
        Map<String, JointReadingEvidence> dedup = new LinkedHashMap<>();
        for (PaperResearchRelation relation : relations) {
            String text = coreSide ? relation.getCoreEvidence() : relation.getRelatedEvidence();
            Integer page = coreSide ? relation.getCorePage() : relation.getRelatedPage();
            if ((text == null || text.isBlank()) && page == null) {
                continue;
            }
            String key = (page == null ? "?" : page) + "|" + (text == null ? "" : text.trim());
            if (dedup.containsKey(key)) {
                continue;
            }
            PaperMainlineNode node = relation.getCoreMainlineNodeId() == null
                    ? null : methodNodes.get(relation.getCoreMainlineNodeId());
            String nodeTitle;
            if (coreSide) {
                nodeTitle = node != null && node.getTitle() != null && !node.getTitle().isBlank()
                        ? node.getTitle() : relation.getCoreObject();
            } else {
                nodeTitle = relation.getRelatedObject() != null && !relation.getRelatedObject().isBlank()
                        ? relation.getRelatedObject()
                        : (node == null ? null : node.getTitle());
            }
            Long evidenceId = relation.getId() == null ? null : relation.getId() * 2L + (coreSide ? 0L : 1L);
            dedup.put(key, new JointReadingEvidence(evidenceId, relation.getCoreMainlineNodeId(), nodeTitle,
                    "METHOD", relation.getRelationType(), relation.getRelationLabel(),
                    "DIRECT", "RESEARCH_RELATION", null, page, null, text,
                    relation.getExplanation(), false));
        }
        List<JointReadingEvidence> evidences = new ArrayList<>(dedup.values());
        evidences.sort((left, right) -> {
            int leftPage = left.pageNumber() == null ? Integer.MAX_VALUE : left.pageNumber();
            int rightPage = right.pageNumber() == null ? Integer.MAX_VALUE : right.pageNumber();
            if (leftPage != rightPage) {
                return Integer.compare(leftPage, rightPage);
            }
            return Long.compare(left.evidenceId() == null ? Long.MAX_VALUE : left.evidenceId(),
                    right.evidenceId() == null ? Long.MAX_VALUE : right.evidenceId());
        });
        String fileType = null;
        if (paper.getFileId() != null) {
            StoredFile file = fileMapper.selectById(paper.getFileId());
            if (file != null) {
                fileType = file.getFileType();
            }
        }
        return new ResearchRelationJointPaper(paper.getId(), paper.getTitle(), paper.getFileId(),
                fileType, paper.getPageCount(), role, evidences);
    }

    private int confidenceRank(String confidence) {
        if ("HIGH".equals(confidence)) {
            return 3;
        }
        if ("MEDIUM".equals(confidence)) {
            return 2;
        }
        return "LOW".equals(confidence) ? 1 : 0;
    }

    /** 已确认优先于待确认，再其次驳回 */
    private int confirmRank(String confirmStatus) {
        if (CONFIRM_CONFIRMED.equals(confirmStatus)) {
            return 0;
        }
        if (CONFIRM_PENDING.equals(confirmStatus)) {
            return 1;
        }
        return 2;
    }

    /** 用户确认或驳回某条研究关系。 */
    public ResearchRelationAnalysisResponse confirm(Long projectId, Long relationId,
                                                    ResearchRelationConfirmRequest request,
                                                    Long userId, String roleCode) {
        if (request == null || request.confirmed() == null) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "缺少确认状态");
        }
        PaperResearchRelation relation = relationMapper.selectById(relationId);
        if (relation == null || (relation.getDeleted() != null && relation.getDeleted() != 0L)
                || !Objects.equals(relation.getProjectId(), projectId)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "研究关系不存在或已删除");
        }
        paperService.requireAccessibleInProject(projectId, relation.getCorePaperId(), userId, roleCode);
        String confirmStatus = request.confirmed() ? CONFIRM_CONFIRMED : CONFIRM_REJECTED;
        relation.setConfirmStatus(confirmStatus);
        relation.setConfirmedBy(userId);
        relation.setConfirmedAt(LocalDateTime.now());
        relationMapper.updateById(relation);
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("relationId", relationId);
        detail.put("analysisId", relation.getAnalysisId());
        detail.put("confirmStatus", confirmStatus);
        auditService.record(userId, "RESEARCH_RELATION_CONFIRM", "PAPER", relation.getCorePaperId(), detail);
        return getPair(projectId, relation.getCorePaperId(), relation.getRelatedPaperId(), userId, roleCode);
    }

    // ------------------------------------------------------------------ 任务执行

    public void execute(TaskRecord task) {
        Long projectId = task.getProjectId();
        Long userId = task.getUserId() == null ? task.getCreatedBy() : task.getUserId();
        Map<String, Object> payload = parseMap(task.getOutputData());
        Long corePaperId = payload == null ? null : longValue(payload.get("corePaperId"));
        Long relatedPaperId = payload == null ? null : longValue(payload.get("relatedPaperId"));
        if (relatedPaperId == null) {
            relatedPaperId = task.getBusinessId();
        }
        Long sourceReferenceId = payload == null ? null : longValue(payload.get("referenceId"));
        if (projectId == null || corePaperId == null || relatedPaperId == null) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "研究关系分析任务缺少核心论文或关联论文");
        }
        Paper corePaper = paperMapper.selectById(corePaperId);
        Paper relatedPaper = paperMapper.selectById(relatedPaperId);
        if (corePaper == null || isDeleted(corePaper) || relatedPaper == null || isDeleted(relatedPaper)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "核心论文或关联论文不存在或已删除");
        }
        PaperBasicExtraction relatedExtraction = latestExtraction(projectId, relatedPaperId);
        if (relatedExtraction == null || !isUsableExtraction(relatedExtraction)) {
            String message = "关联论文尚未完成基础研究信息提取，无法分析研究关系";
            recordFailure(projectId, task, corePaperId, relatedPaperId, sourceReferenceId, userId,
                    relatedExtraction == null ? null : relatedExtraction.getId(), message);
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, message);
        }
        PaperMainline coreMainline = latestMainline(projectId, corePaperId);
        PaperBasicExtraction coreExtraction = latestExtraction(projectId, corePaperId);
        String fingerprint = computeFingerprint(corePaper, relatedPaper, coreMainline,
                coreExtraction, relatedExtraction);
        String systemPrompt = promptTemplates.paperRelationAnalysis();
        String userPrompt = buildUserPrompt(projectId, corePaper, relatedPaper, coreMainline,
                coreExtraction, relatedExtraction);
        Map<Integer, String> corePages = loadPageTexts(corePaperId);
        Map<Integer, String> relatedPages = loadPageTexts(relatedPaperId);

        EffectiveModelResolver.ResolvedModel model =
                modelResolver.resolveSnapshot(userId, task.getModelProfileId());
        ModelCallContext.open(userId, null, task.getId(), TASK_TYPE);
        boolean failureRecorded = false;
        try {
            taskService.updateProgress(task.getId(), 30);
            quotaService.consume(userId, BUSINESS_TYPE, 1, "核心论文与关联论文重要研究关系分析");
            String raw = model.client().complete(systemPrompt, userPrompt);
            Set<Long> methodNodeIds = loadMethodNodeIds(coreMainline);
            ValidationResult result = validateResponse(raw, corePaper, relatedPaper, corePages, relatedPages,
                    methodNodeIds);
            if (result == null) {
                String message = "模型未返回有效的研究关系分析结果";
                recordFailure(projectId, task, corePaperId, relatedPaperId, sourceReferenceId, userId,
                        relatedExtraction.getId(), message);
                failureRecorded = true;
                throw new BusinessException(ResultCode.MODEL_CALL_FAILED, message);
            }
            String status = resolveStatus(result);
            Long analysisId = persistSuccess(projectId, task, corePaperId, relatedPaperId, sourceReferenceId,
                    userId, model, coreMainline, coreExtraction, relatedExtraction, fingerprint,
                    status, result);
            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("taskId", task.getId());
            detail.put("analysisId", analysisId);
            detail.put("corePaperId", corePaperId);
            detail.put("relatedPaperId", relatedPaperId);
            detail.put("status", status);
            detail.put("relationCount", result.relations.size());
            auditService.record(userId, "RESEARCH_RELATION_ANALYZED", "PAPER", corePaperId, detail);
            log.info("研究关系分析完成 taskId={} analysisId={} core={} related={} status={} relations={}",
                    task.getId(), analysisId, corePaperId, relatedPaperId, status, result.relations.size());
        } catch (BusinessException ex) {
            if (!failureRecorded && ex.getResultCode() != ResultCode.QUOTA_EXCEEDED) {
                recordFailure(projectId, task, corePaperId, relatedPaperId, sourceReferenceId, userId,
                        relatedExtraction.getId(), safeMessage(ex));
            }
            throw ex;
        } catch (RuntimeException ex) {
            String message = "研究关系分析失败：" + safeMessage(ex);
            recordFailure(projectId, task, corePaperId, relatedPaperId, sourceReferenceId, userId,
                    relatedExtraction.getId(), message);
            throw new BusinessException(ResultCode.MODEL_CALL_FAILED, message);
        } finally {
            ModelCallContext.clear();
        }
    }

    // ------------------------------------------------------------------ 提示词上下文

    private String buildUserPrompt(Long projectId, Paper corePaper, Paper relatedPaper,
                                   PaperMainline coreMainline, PaperBasicExtraction coreExtraction,
                                   PaperBasicExtraction relatedExtraction) {
        StringBuilder prompt = new StringBuilder();
        prompt.append("【核心论文】\n");
        appendPaperMeta(prompt, corePaper);
        String mainlineContext = buildMainlineContext(projectId, corePaper.getId(), coreMainline);
        if (!mainlineContext.isBlank()) {
            prompt.append("核心论文研究主线节点：\n").append(mainlineContext).append('\n');
        }
        if (coreExtraction != null && isUsableExtraction(coreExtraction)) {
            prompt.append("核心论文基础提取信息：\n")
                    .append(formatExtraction(coreExtraction.getId())).append('\n');
        }
        prompt.append("核心论文正文片段（带物理页标记，可能截断）：\n")
                .append(buildChunkContext(corePaper.getId(), MAX_CONTEXT_CHARS_PER_PAPER)).append('\n');

        prompt.append("\n【关联论文】\n");
        appendPaperMeta(prompt, relatedPaper);
        prompt.append("关联论文基础提取信息（含证据与页码）：\n")
                .append(formatExtraction(relatedExtraction.getId())).append('\n');
        prompt.append("关联论文正文片段（带物理页标记，可能截断）：\n")
                .append(buildChunkContext(relatedPaper.getId(), MAX_CONTEXT_CHARS_PER_PAPER)).append('\n');

        prompt.append("\n请只分析上述核心论文与这篇关联论文之间的重要研究关系，按系统要求输出一个合法 JSON 对象。")
                .append("关系双方必须给出各自原文证据与对应页码，证据不足时标记 INSUFFICIENT，无法判断时输出 UNCERTAIN。");
        return prompt.toString();
    }

    private void appendPaperMeta(StringBuilder prompt, Paper paper) {
        prompt.append("标题：").append(safeText(paper.getTitle(), "未提供")).append('\n');
        prompt.append("作者：").append(safeText(paper.getAuthors(), "未提供")).append('\n');
        prompt.append("年份：").append(paper.getPublicationYear() == null ? "未提供" : paper.getPublicationYear())
                .append("；总页数：").append(paper.getPageCount() == null ? "未提供" : paper.getPageCount()).append('\n');
        prompt.append("摘要：").append(paper.getAbstractText() == null || paper.getAbstractText().isBlank()
                ? "摘要缺失" : truncate(paper.getAbstractText(), 1500)).append('\n');
        prompt.append("关键词：").append(safeText(paper.getKeywords(), "未提供")).append('\n');
    }

    private String buildMainlineContext(Long projectId, Long corePaperId, PaperMainline mainline) {
        if (mainline == null) {
            return "";
        }
        List<PaperMainlineNode> nodes = paperMainlineNodeMapper.selectList(
                new LambdaQueryWrapper<PaperMainlineNode>()
                        .eq(PaperMainlineNode::getMainlineId, mainline.getId())
                        .eq(PaperMainlineNode::getDeleted, 0L)
                        .orderByAsc(PaperMainlineNode::getSortOrder)
                        .orderByAsc(PaperMainlineNode::getId)
                        .last("LIMIT 40"));
        if (nodes == null || nodes.isEmpty()) {
            return "";
        }
        StringBuilder builder = new StringBuilder();
        for (PaperMainlineNode node : nodes) {
            builder.append("- nodeId=").append(node.getId()).append(" [")
                    .append(safeText(node.getStage(), "阶段")).append("] ")
                    .append(safeText(node.getTitle(), "未命名节点"));
            if (node.getMethodMark() != null && !node.getMethodMark().isBlank()) {
                builder.append("（方法标记：").append(node.getMethodMark()).append("）");
            }
            String detail = firstNonBlank(node.getSummary(), node.getContent());
            if (detail != null) {
                builder.append("：").append(truncate(detail, 160));
            }
            builder.append('\n');
        }
        return builder.toString();
    }

    private String formatExtraction(Long extractionId) {
        List<PaperBasicExtractionItem> items = basicExtractionItemMapper.selectList(
                new LambdaQueryWrapper<PaperBasicExtractionItem>()
                        .eq(PaperBasicExtractionItem::getExtractionId, extractionId)
                        .eq(PaperBasicExtractionItem::getDeleted, 0L)
                        .orderByAsc(PaperBasicExtractionItem::getSortOrder)
                        .orderByAsc(PaperBasicExtractionItem::getId));
        if (items == null || items.isEmpty()) {
            return "（暂无基础提取明细）\n";
        }
        StringBuilder builder = new StringBuilder();
        for (PaperBasicExtractionItem item : items) {
            builder.append("- ").append(safeText(item.getFieldLabel(), item.getFieldKey())).append("：")
                    .append(truncate(safeText(item.getContent(), "论文未提及"), 500));
            if (item.getEvidenceText() != null && !item.getEvidenceText().isBlank()) {
                builder.append("（证据：").append(truncate(item.getEvidenceText(), 200));
                if (item.getPageNumber() != null) {
                    builder.append("，第 ").append(item.getPageNumber()).append(" 页");
                }
                builder.append("；状态：").append(item.getExtractionStatus()).append("）");
            } else {
                builder.append("（状态：").append(item.getExtractionStatus()).append("）");
            }
            builder.append('\n');
        }
        return builder.toString();
    }

    private String buildChunkContext(Long paperId, int maxChars) {
        List<PaperChunk> chunks = paperChunkMapper.selectList(new LambdaQueryWrapper<PaperChunk>()
                .eq(PaperChunk::getPaperId, paperId)
                .eq(PaperChunk::getDeleted, 0L)
                .orderByAsc(PaperChunk::getChunkIndex)
                .last("LIMIT " + MAX_CHUNKS));
        StringBuilder builder = new StringBuilder();
        int lastPage = -1;
        if (chunks != null) {
            for (PaperChunk chunk : chunks) {
                if (chunk.getPageNumber() != null && chunk.getPageNumber() != lastPage) {
                    builder.append("\n[第").append(chunk.getPageNumber()).append("页]\n");
                    lastPage = chunk.getPageNumber();
                }
                builder.append(chunk.getChunkText()).append('\n');
                if (builder.length() >= maxChars) {
                    break;
                }
            }
        }
        return builder.length() > maxChars ? builder.substring(0, maxChars) : builder.toString();
    }

    // ------------------------------------------------------------------ 解析与校验

    private ValidationResult validateResponse(String raw, Paper corePaper, Paper relatedPaper,
                                              Map<Integer, String> corePageTexts,
                                              Map<Integer, String> relatedPageTexts,
                                              Set<Long> methodNodeIds) {
        Map<String, Object> root = parseMap(raw);
        if (root == null) {
            return null;
        }
        String judgement = upper(text(root.get("judgement")));
        if (judgement == null || !JUDGEMENTS.contains(judgement)) {
            Object rawRelations = root.get("relations");
            judgement = rawRelations instanceof List<?> list && !list.isEmpty() ? "RELATED" : null;
        }
        if (judgement == null) {
            return null;
        }
        String summary = firstNonBlank(text(root.get("summary")),
                firstNonBlank(text(root.get("noRelationReason")), text(root.get("cannotJudgeReason"))));
        List<RelationDraft> relations = new ArrayList<>();
        Object rawRelations = root.get("relations");
        if (rawRelations instanceof List<?> list) {
            for (Object element : list) {
                if (!(element instanceof Map<?, ?> item)) {
                    continue;
                }
                String relationType = upper(text(item.get("relationType")));
                if (relationType == null || !RELATION_LABELS.containsKey(relationType)) {
                    continue;
                }
                String explanation = trimToNull(text(item.get("explanation")));
                if (explanation == null) {
                    continue;
                }
                RelationDraft draft = new RelationDraft();
                draft.relationType = relationType;
                draft.relationLabel = RELATION_LABELS.get(relationType);
                Long nodeId = longValue(item.get("coreMainlineNodeId"));
                draft.coreMainlineNodeId = nodeId != null && methodNodeIds != null
                        && methodNodeIds.contains(nodeId) ? nodeId : null;
                draft.coreObject = truncate(trimToNull(text(item.get("coreObject"))), 500);
                draft.relatedObject = truncate(trimToNull(text(item.get("relatedObject"))), 500);
                draft.explanation = truncate(explanation, 4000);
                draft.coreEvidence = truncate(trimToNull(text(item.get("coreEvidence"))), 4000);
                draft.relatedEvidence = truncate(trimToNull(text(item.get("relatedEvidence"))), 4000);
                draft.corePage = intValue(item.get("corePage"));
                draft.relatedPage = intValue(item.get("relatedPage"));
                draft.confidence = upper(text(item.get("confidence")));
                if (draft.confidence == null || !CONFIDENCES.contains(draft.confidence)) {
                    draft.confidence = "LOW";
                }
                Integer coreLocatedPage = verifyEvidence(draft.coreEvidence, draft.corePage, corePageTexts,
                        corePaper.getPageCount());
                boolean coreVerified = coreLocatedPage != null;
                draft.corePage = coreLocatedPage;
                Integer relatedLocatedPage = verifyEvidence(draft.relatedEvidence, draft.relatedPage,
                        relatedPageTexts, relatedPaper.getPageCount());
                boolean relatedVerified = relatedLocatedPage != null;
                draft.relatedPage = relatedLocatedPage;
                boolean supported = coreVerified && relatedVerified;
                draft.evidenceStatus = supported ? EVIDENCE_SUPPORTED : EVIDENCE_INSUFFICIENT;
                if (!supported) {
                    if ("HIGH".equals(draft.confidence)) {
                        draft.confidence = "MEDIUM";
                    }
                    draft.explanation = appendReason(draft.explanation,
                            "双方原文证据不足或未能精确匹配页码，已标记待确认，请人工核对");
                }
                relations.add(draft);
            }
        }
        ValidationResult result = new ValidationResult();
        result.judgement = judgement;
        result.summary = truncate(summary, MAX_SUMMARY_CHARS);
        result.relations = relations;
        return result;
    }

    /**
     * 校验原文证据与页码：证据需在对应页码正文中出现；未命中时尝试在全文中定位并修正页码；
     * 仍无法定位则返回 null（清除页码并标记证据不足），避免伪造精确定位。
     * 返回定位成功的物理页码。
     */
    private Integer verifyEvidence(String evidence, Integer page, Map<Integer, String> pageTexts, Integer pageCount) {
        if (evidence == null || evidence.isBlank()) {
            return null;
        }
        String normalizedEvidence = normalizeForMatch(evidence);
        if (normalizedEvidence.length() < 4) {
            return null;
        }
        if (pageTexts == null || pageTexts.isEmpty()) {
            return null;
        }
        if (page != null && (page < 1 || (pageCount != null && pageCount > 0 && page > pageCount))) {
            page = null;
        }
        if (page != null) {
            String pageText = pageTexts.get(page);
            if (pageText != null && normalizeForMatch(pageText).contains(normalizedEvidence)) {
                return page;
            }
        }
        for (Map.Entry<Integer, String> entry : pageTexts.entrySet()) {
            if (entry.getValue() != null
                    && normalizeForMatch(entry.getValue()).contains(normalizedEvidence)) {
                return entry.getKey();
            }
        }
        return null;
    }

    private String resolveStatus(ValidationResult result) {
        if (!result.relations.isEmpty()) {
            return STATUS_RELATION_FOUND;
        }
        if ("NO_RELATION".equals(result.judgement)) {
            return STATUS_NO_RELATION;
        }
        if ("UNCERTAIN".equals(result.judgement)) {
            return STATUS_UNCERTAIN;
        }
        return STATUS_UNCERTAIN;
    }

    // ------------------------------------------------------------------ 落库

    private Long persistSuccess(Long projectId, TaskRecord task, Long corePaperId, Long relatedPaperId,
                                Long sourceReferenceId, Long userId, EffectiveModelResolver.ResolvedModel model,
                                PaperMainline coreMainline, PaperBasicExtraction coreExtraction,
                                PaperBasicExtraction relatedExtraction, String fingerprint,
                                String status, ValidationResult result) {
        LocalDateTime now = LocalDateTime.now();
        PaperRelationAnalysis analysis = new PaperRelationAnalysis();
        analysis.setProjectId(projectId);
        analysis.setCorePaperId(corePaperId);
        analysis.setRelatedPaperId(relatedPaperId);
        analysis.setSourceReferenceId(sourceReferenceId);
        analysis.setRelationVersion(nextVersion(projectId, corePaperId, relatedPaperId));
        analysis.setStatus(status);
        String summary = result.summary;
        if ((summary == null || summary.isBlank()) && STATUS_UNCERTAIN.equals(status)
                && result.relations.isEmpty() && "RELATED".equals(result.judgement)) {
            summary = "模型判断存在相关性，但未给出符合规范的有效研究关系";
        }
        analysis.setSummary(truncate(summary, MAX_SUMMARY_CHARS));
        analysis.setInputFingerprint(fingerprint);
        analysis.setCoreMainlineId(coreMainline == null ? null : coreMainline.getId());
        analysis.setCoreMainlineVersion(coreMainline == null ? null : coreMainline.getVersionNo());
        analysis.setCoreBasicExtractionId(coreExtraction == null ? null : coreExtraction.getId());
        analysis.setRelatedBasicExtractionId(relatedExtraction.getId());
        analysis.setModelName(model.modelName());
        analysis.setModelProfileId(model.profileId());
        analysis.setTaskId(task.getId());
        analysis.setAnalyzedAt(now);
        analysis.setStale(0);
        analysis.setCreatedBy(userId);
        analysis.setUpdatedBy(userId);
        analysis.setDeleted(0L);
        analysisMapper.insert(analysis);

        int order = 0;
        for (RelationDraft draft : result.relations) {
            PaperResearchRelation relation = new PaperResearchRelation();
            relation.setAnalysisId(analysis.getId());
            relation.setProjectId(projectId);
            relation.setCorePaperId(corePaperId);
            relation.setRelatedPaperId(relatedPaperId);
            relation.setCoreMainlineNodeId(draft.coreMainlineNodeId);
            relation.setRelationType(draft.relationType);
            relation.setRelationLabel(draft.relationLabel);
            relation.setCoreObject(draft.coreObject);
            relation.setRelatedObject(draft.relatedObject);
            relation.setExplanation(draft.explanation);
            relation.setCoreEvidence(draft.coreEvidence);
            relation.setCorePage(draft.corePage);
            relation.setRelatedEvidence(draft.relatedEvidence);
            relation.setRelatedPage(draft.relatedPage);
            relation.setConfidence(draft.confidence);
            relation.setEvidenceStatus(draft.evidenceStatus);
            relation.setConfirmStatus(CONFIRM_PENDING);
            relation.setSortOrder(order++);
            relation.setDeleted(0L);
            relationMapper.insert(relation);
        }
        return analysis.getId();
    }

    private void recordFailure(Long projectId, TaskRecord task, Long corePaperId, Long relatedPaperId,
                               Long sourceReferenceId, Long userId, Long relatedExtractionId, String message) {
        try {
            LocalDateTime now = LocalDateTime.now();
            PaperRelationAnalysis analysis = new PaperRelationAnalysis();
            analysis.setProjectId(projectId);
            analysis.setCorePaperId(corePaperId);
            analysis.setRelatedPaperId(relatedPaperId);
            analysis.setSourceReferenceId(sourceReferenceId);
            analysis.setRelationVersion(nextVersion(projectId, corePaperId, relatedPaperId));
            analysis.setStatus(STATUS_FAILED);
            analysis.setErrorMessage(truncate(message == null || message.isBlank() ? "研究关系分析失败" : message,
                    MAX_ERROR_CHARS));
            analysis.setRelatedBasicExtractionId(relatedExtractionId);
            analysis.setTaskId(task == null ? null : task.getId());
            analysis.setAnalyzedAt(now);
            analysis.setStale(0);
            analysis.setCreatedBy(userId);
            analysis.setUpdatedBy(userId);
            analysis.setDeleted(0L);
            analysisMapper.insert(analysis);
        } catch (RuntimeException ex) {
            log.warn("记录研究关系分析失败状态异常 projectId={} core={} related={} error={}",
                    projectId, corePaperId, relatedPaperId, safeMessage(ex));
        }
    }

    // ------------------------------------------------------------------ 过期检测与响应组装

    private boolean refreshStale(PaperRelationAnalysis analysis) {
        if (analysis == null) {
            return false;
        }
        if (analysis.getStale() != null && analysis.getStale() == 1) {
            return true;
        }
        if (STATUS_FAILED.equals(analysis.getStatus())) {
            return false;
        }
        Paper corePaper = paperMapper.selectById(analysis.getCorePaperId());
        Paper relatedPaper = paperMapper.selectById(analysis.getRelatedPaperId());
        String reason = null;
        if (corePaper == null || isDeleted(corePaper) || relatedPaper == null || isDeleted(relatedPaper)) {
            reason = "核心论文或关联论文已删除，原关系结果可能失效";
        } else {
            PaperMainline mainline = latestMainline(analysis.getProjectId(), analysis.getCorePaperId());
            PaperBasicExtraction coreExt = latestExtraction(analysis.getProjectId(), analysis.getCorePaperId());
            PaperBasicExtraction relatedExt = latestExtraction(analysis.getProjectId(), analysis.getRelatedPaperId());
            String current = computeFingerprint(corePaper, relatedPaper, mainline, coreExt, relatedExt);
            if (analysis.getInputFingerprint() == null || !analysis.getInputFingerprint().equals(current)) {
                reason = "核心论文研究主线或论文基础提取内容已变化，可能需要重新分析";
            }
        }
        if (reason == null) {
            return false;
        }
        LocalDateTime now = LocalDateTime.now();
        analysisMapper.update(null, new UpdateWrapper<PaperRelationAnalysis>()
                .eq("id", analysis.getId())
                .set("stale", 1)
                .set("stale_reason", reason)
                .set("stale_at", now)
                .set("updated_at", now));
        analysis.setStale(1);
        analysis.setStaleReason(reason);
        analysis.setStaleAt(now);
        return true;
    }

    private ResearchRelationAnalysisResponse toResponse(PaperRelationAnalysis analysis) {
        Paper corePaper = paperMapper.selectById(analysis.getCorePaperId());
        Paper relatedPaper = paperMapper.selectById(analysis.getRelatedPaperId());
        List<PaperResearchRelation> relations = relationMapper.selectList(
                new LambdaQueryWrapper<PaperResearchRelation>()
                        .eq(PaperResearchRelation::getAnalysisId, analysis.getId())
                        .eq(PaperResearchRelation::getDeleted, 0L)
                        .orderByAsc(PaperResearchRelation::getSortOrder)
                        .orderByAsc(PaperResearchRelation::getId));
        List<ResearchRelationItemResponse> items = new ArrayList<>();
        if (relations != null) {
            for (PaperResearchRelation relation : relations) {
                items.add(toItemResponse(relation));
            }
        }
        return new ResearchRelationAnalysisResponse(analysis.getId(), analysis.getProjectId(),
                analysis.getCorePaperId(), analysis.getRelatedPaperId(),
                corePaper == null ? null : corePaper.getTitle(),
                relatedPaper == null ? null : relatedPaper.getTitle(),
                analysis.getRelationVersion(), analysis.getStatus(), analysis.getSummary(),
                analysis.getErrorMessage(), analysis.getStale() != null && analysis.getStale() == 1,
                analysis.getStaleReason(), analysis.getStaleAt(), analysis.getCoreMainlineId(),
                analysis.getCoreMainlineVersion(), analysis.getCoreBasicExtractionId(),
                analysis.getRelatedBasicExtractionId(), analysis.getModelName(), analysis.getAnalyzedAt(), items);
    }

    // ------------------------------------------------------------------ 数据加载与指纹

    private String computeFingerprint(Paper corePaper, Paper relatedPaper, PaperMainline mainline,
                                      PaperBasicExtraction coreExt, PaperBasicExtraction relatedExt) {
        StringBuilder raw = new StringBuilder();
        raw.append("core:").append(corePaper.getId()).append(':')
                .append(nullToEmpty(corePaper.getTitle())).append(':')
                .append(corePaper.getUpdatedAt()).append(':')
                .append(nullToEmpty(corePaper.getAbstractText())).append(':')
                .append(corePaper.getPageCount());
        raw.append("|mainline:");
        if (mainline != null) {
            raw.append(mainline.getId()).append(':').append(mainline.getVersionNo()).append(':')
                    .append(mainline.getUpdatedAt());
        }
        raw.append("|mainlineNodes:")
                .append(mainlineNodesFingerprint(mainline == null ? null : mainline.getId()));
        raw.append("|coreExt:");
        if (coreExt != null) {
            raw.append(coreExt.getId()).append(':').append(coreExt.getStatus());
        }
        raw.append("|related:").append(relatedPaper.getId()).append(':')
                .append(nullToEmpty(relatedPaper.getTitle())).append(':')
                .append(relatedPaper.getUpdatedAt()).append(':')
                .append(nullToEmpty(relatedPaper.getAbstractText()));
        raw.append("|relatedExt:");
        if (relatedExt != null) {
            raw.append(relatedExt.getId()).append(':').append(relatedExt.getStatus());
        }
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(raw.toString().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (Exception ex) {
            return String.valueOf(raw.toString().hashCode());
        }
    }

    /** 研究主线节点指纹：即使节点被直接编辑而主记录时间未变，也能识别输入内容变化。 */
    private String mainlineNodesFingerprint(Long mainlineId) {
        if (mainlineId == null) {
            return "";
        }
        List<PaperMainlineNode> nodes = paperMainlineNodeMapper.selectList(
                new LambdaQueryWrapper<PaperMainlineNode>()
                        .eq(PaperMainlineNode::getMainlineId, mainlineId)
                        .eq(PaperMainlineNode::getDeleted, 0L)
                        .orderByAsc(PaperMainlineNode::getId));
        if (nodes == null || nodes.isEmpty()) {
            return "";
        }
        StringBuilder builder = new StringBuilder();
        for (PaperMainlineNode node : nodes) {
            builder.append(node.getId()).append(':').append(node.getUpdatedAt()).append(':')
                    .append(nullToEmpty(node.getTitle())).append(':')
                    .append(truncate(firstNonBlank(node.getSummary(), node.getContent()), 200)).append(';');
        }
        return builder.toString();
    }

    private PaperMainline latestMainline(Long projectId, Long paperId) {
        List<PaperMainline> rows = paperMainlineMapper.selectList(new LambdaQueryWrapper<PaperMainline>()
                .eq(PaperMainline::getProjectId, projectId)
                .eq(PaperMainline::getPaperId, paperId)
                .eq(PaperMainline::getStatus, "READY")
                .eq(PaperMainline::getDeleted, 0L)
                .orderByDesc(PaperMainline::getVersionNo)
                .orderByDesc(PaperMainline::getId)
                .last("LIMIT 1"));
        return rows == null || rows.isEmpty() ? null : rows.get(0);
    }

    private PaperBasicExtraction latestExtraction(Long projectId, Long paperId) {
        List<PaperBasicExtraction> rows = basicExtractionMapper.selectList(
                new LambdaQueryWrapper<PaperBasicExtraction>()
                        .eq(PaperBasicExtraction::getProjectId, projectId)
                        .eq(PaperBasicExtraction::getPaperId, paperId)
                        .eq(PaperBasicExtraction::getDeleted, 0L)
                        .orderByDesc(PaperBasicExtraction::getExtractionVersion)
                        .orderByDesc(PaperBasicExtraction::getId)
                        .last("LIMIT 1"));
        return rows == null || rows.isEmpty() ? null : rows.get(0);
    }

    private boolean isUsableExtraction(PaperBasicExtraction extraction) {
        return extraction != null && ("COMPLETED".equals(extraction.getStatus())
                || "PARTIAL".equals(extraction.getStatus()));
    }

    private PaperRelationAnalysis findLatest(Long projectId, Long corePaperId, Long relatedPaperId) {
        List<PaperRelationAnalysis> rows = analysisMapper.selectList(
                new LambdaQueryWrapper<PaperRelationAnalysis>()
                        .eq(PaperRelationAnalysis::getProjectId, projectId)
                        .eq(PaperRelationAnalysis::getCorePaperId, corePaperId)
                        .eq(PaperRelationAnalysis::getRelatedPaperId, relatedPaperId)
                        .eq(PaperRelationAnalysis::getDeleted, 0L)
                        .orderByDesc(PaperRelationAnalysis::getRelationVersion)
                        .orderByDesc(PaperRelationAnalysis::getId)
                        .last("LIMIT 1"));
        return rows == null || rows.isEmpty() ? null : rows.get(0);
    }

    private int nextVersion(Long projectId, Long corePaperId, Long relatedPaperId) {
        List<PaperRelationAnalysis> latest = analysisMapper.selectList(
                new LambdaQueryWrapper<PaperRelationAnalysis>()
                        .eq(PaperRelationAnalysis::getProjectId, projectId)
                        .eq(PaperRelationAnalysis::getCorePaperId, corePaperId)
                        .eq(PaperRelationAnalysis::getRelatedPaperId, relatedPaperId)
                        .eq(PaperRelationAnalysis::getDeleted, 0L)
                        .orderByDesc(PaperRelationAnalysis::getRelationVersion)
                        .orderByDesc(PaperRelationAnalysis::getId)
                        .last("LIMIT 1"));
        if (latest == null || latest.isEmpty() || latest.get(0).getRelationVersion() == null) {
            return 1;
        }
        return latest.get(0).getRelationVersion() + 1;
    }

    private List<Long> loadIncludedRelatedPaperIds(Long projectId, Long corePaperId) {
        List<ReferencePaper> refs = referencePaperMapper.selectList(new LambdaQueryWrapper<ReferencePaper>()
                .eq(ReferencePaper::getProjectId, projectId)
                .eq(ReferencePaper::getCorePaperId, corePaperId)
                .eq(ReferencePaper::getIncludedStatus, "INCLUDED")
                .eq(ReferencePaper::getDeleted, 0L));
        Set<Long> ids = new LinkedHashSet<>();
        if (refs != null) {
            for (ReferencePaper ref : refs) {
                if (ref.getIncludedPaperId() != null && !Objects.equals(ref.getIncludedPaperId(), corePaperId)) {
                    PaperBasicExtraction extraction = latestExtraction(projectId, ref.getIncludedPaperId());
                    if (extraction != null && isUsableExtraction(extraction)) {
                        ids.add(ref.getIncludedPaperId());
                    }
                }
            }
        }
        return new ArrayList<>(ids);
    }

    private Long findSourceReferenceId(Long projectId, Long corePaperId, Long relatedPaperId) {
        List<ReferencePaper> refs = referencePaperMapper.selectList(new LambdaQueryWrapper<ReferencePaper>()
                .eq(ReferencePaper::getProjectId, projectId)
                .eq(ReferencePaper::getCorePaperId, corePaperId)
                .eq(ReferencePaper::getIncludedPaperId, relatedPaperId)
                .eq(ReferencePaper::getIncludedStatus, "INCLUDED")
                .eq(ReferencePaper::getDeleted, 0L)
                .orderByDesc(ReferencePaper::getId)
                .last("LIMIT 1"));
        return refs == null || refs.isEmpty() ? null : refs.get(0).getId();
    }

    private Map<Integer, String> loadPageTexts(Long paperId) {
        List<PaperPage> pages = paperPageMapper.selectList(new LambdaQueryWrapper<PaperPage>()
                .eq(PaperPage::getPaperId, paperId)
                .eq(PaperPage::getDeleted, 0L)
                .orderByAsc(PaperPage::getPageNumber));
        Map<Integer, String> map = new LinkedHashMap<>();
        if (pages != null) {
            for (PaperPage page : pages) {
                if (page.getPageNumber() != null && page.getPageText() != null) {
                    map.put(page.getPageNumber(), page.getPageText());
                }
            }
        }
        return map;
    }

    // ------------------------------------------------------------------ 通用工具

    private boolean isDeleted(Paper paper) {
        return paper.getDeleted() != null && paper.getDeleted() != 0L;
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

    private String normalizeForMatch(String text) {
        if (text == null) {
            return "";
        }
        return text.replace("…", "").replace("...", "")
                .toLowerCase(Locale.ROOT)
                .replaceAll("[\\s\\p{Punct}，。；：、！？（）【】《》“”‘’—–-]+", "");
    }

    private String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private String firstNonBlank(String first, String second) {
        return first != null && !first.isBlank() ? first : second;
    }

    private String appendReason(String current, String addition) {
        if (addition == null || addition.isBlank()) {
            return current;
        }
        if (current == null || current.isBlank()) {
            return addition;
        }
        String combined = current + "；" + addition;
        return combined.length() > 4500 ? combined.substring(0, 4500) : combined;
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

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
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

    private Integer intValue(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        String text = text(value);
        if (text == null) {
            return null;
        }
        try {
            return Integer.parseInt(text);
        } catch (NumberFormatException ex) {
            return null;
        }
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

    private ResearchRelationItemResponse toItemResponse(PaperResearchRelation relation) {
        return new ResearchRelationItemResponse(relation.getId(), relation.getCoreMainlineNodeId(),
                relation.getRelationType(), relation.getRelationLabel(), relation.getCoreObject(),
                relation.getRelatedObject(), relation.getExplanation(), relation.getCoreEvidence(),
                relation.getCorePage(), relation.getRelatedEvidence(), relation.getRelatedPage(),
                relation.getConfidence(), relation.getEvidenceStatus(), relation.getConfirmStatus(),
                relation.getConfirmedBy(), relation.getConfirmedAt());
    }

    private Set<Long> loadMethodNodeIds(PaperMainline mainline) {
        if (mainline == null) {
            return Set.of();
        }
        List<PaperMainlineNode> nodes = paperMainlineNodeMapper.selectList(
                new LambdaQueryWrapper<PaperMainlineNode>()
                        .eq(PaperMainlineNode::getMainlineId, mainline.getId())
                        .eq(PaperMainlineNode::getDeleted, 0L));
        Set<Long> ids = new LinkedHashSet<>();
        if (nodes != null) {
            for (PaperMainlineNode node : nodes) {
                if ("METHOD".equalsIgnoreCase(node.getStage()) && node.getId() != null) {
                    ids.add(node.getId());
                }
            }
        }
        return ids;
    }

    private static final class RelationDraft {
        private Long coreMainlineNodeId;
        private String relationType;
        private String relationLabel;
        private String coreObject;
        private String relatedObject;
        private String explanation;
        private String coreEvidence;
        private Integer corePage;
        private String relatedEvidence;
        private Integer relatedPage;
        private String confidence;
        private String evidenceStatus;
    }

    private static final class ValidationResult {
        private String judgement;
        private String summary;
        private List<RelationDraft> relations = new ArrayList<>();
    }
}
