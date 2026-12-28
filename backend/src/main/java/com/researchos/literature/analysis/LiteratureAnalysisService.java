package com.researchos.literature.analysis;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.researchos.agent.AgentRun;
import com.researchos.agent.AgentRunService;
import com.researchos.annotation.AnnotationService;
import com.researchos.annotation.dto.AnnotationResponse;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.common.util.JsonUtils;
import com.researchos.literature.Paper;
import com.researchos.literature.PaperChunk;
import com.researchos.literature.PaperSummary;
import com.researchos.literature.PaperService;
import com.researchos.literature.dto.CompareResponse;
import com.researchos.literature.dto.SummaryResponse;
import com.researchos.literature.mapper.PaperChunkMapper;
import com.researchos.literature.mapper.PaperMapper;
import com.researchos.literature.mapper.PaperSummaryMapper;
import com.researchos.memory.dto.MemoryInjection;
import com.researchos.memory.service.MemoryContextService;
import com.researchos.model.EffectiveModelResolver;
import com.researchos.model.ModelClient;
import com.researchos.model.ModelProperties;
import com.researchos.model.PromptTemplates;
import com.researchos.observability.ModelCallContext;
import com.researchos.papergraph.PaperGraphReviewService;
import com.researchos.papergraph.PaperGraphSchema;
import com.researchos.papergraph.dto.PaperGraphDetailResponse;
import com.researchos.report.AnalysisReport;
import com.researchos.report.AnalysisReportService;
import com.researchos.report.dto.ReportResponse;
import com.researchos.task.TaskRecord;
import com.researchos.task.TaskService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 文献智能分析：结构化摘要与多文献比较。
 * 模型输出必须是 JSON；不合法时重试一次，仍失败则落库为 PARTIAL 并保留原文，
 * 让用户看到"部分成功"而不是整个任务失败。
 */
@Service
public class LiteratureAnalysisService {

    private static final Logger log = LoggerFactory.getLogger(LiteratureAnalysisService.class);

    private static final String TYPE_STRUCTURED = "STRUCTURED";
    private static final int MAX_CONTEXT_CHARS = 12000;
    private static final int COMPARE_CONTEXT_CHARS = 3500;
    private static final int MAX_CHUNKS = 60;
    private static final List<String> REQUIRED_SUMMARY_FIELDS = List.of(
            "researchProblem", "method", "dataAndMaterials", "experiments", "results",
            "innovations", "limitations", "conclusions", "keywords", "sources");

    /** 单篇报告节点补充信息的字段中文名；未知技术字段不展示，避免内部键名污染正文 */
    private static final Map<String, String> ATTRIBUTE_LABELS = Map.ofEntries(
            Map.entry("category", "类别"),
            Map.entry("analysisBasis", "分析依据"),
            Map.entry("evidenceLevel", "证据程度"),
            Map.entry("scale", "数据规模"),
            Map.entry("dataScale", "数据规模"),
            Map.entry("source", "数据来源"),
            Map.entry("dataSource", "数据来源"),
            Map.entry("annotation", "标注方式"),
            Map.entry("annotationLevel", "标注级别"),
            Map.entry("realOrSynth", "真实/合成"),
            Map.entry("realOrSynthetic", "真实/合成"),
            Map.entry("modality", "数据模态"),
            Map.entry("domain", "应用领域"),
            Map.entry("role", "作用"),
            Map.entry("function", "作用"),
            Map.entry("purpose", "目的"),
            Map.entry("objective", "实验目的"),
            Map.entry("inputs", "输入"),
            Map.entry("input", "输入"),
            Map.entry("outputs", "输出"),
            Map.entry("output", "输出"),
            Map.entry("upstream", "上游模块"),
            Map.entry("downstream", "下游模块"),
            Map.entry("experimentRole", "在实验中的作用"),
            Map.entry("experimentRoles", "在实验中的作用"),
            Map.entry("experimentUsage", "在实验中的作用"),
            Map.entry("experimentType", "实验类型"),
            Map.entry("setup", "实验设置"),
            Map.entry("settings", "实验设置"),
            Map.entry("environment", "实验设置"),
            Map.entry("findings", "实验发现"),
            Map.entry("experimentFindings", "实验发现"),
            Map.entry("derivation", "推导依据"),
            Map.entry("derivations", "推导依据"),
            Map.entry("application", "论文中的应用"),
            Map.entry("applications", "论文中的应用"),
            Map.entry("parameters", "参数"),
            Map.entry("params", "参数"),
            Map.entry("dataChanges", "数据变化"),
            Map.entry("dataChange", "数据变化"),
            Map.entry("formula", "公式"),
            Map.entry("formulas", "公式"),
            Map.entry("pseudocode", "伪代码"),
            Map.entry("pseudoCode", "伪代码"),
            Map.entry("complexity", "复杂度"),
            Map.entry("steps", "核心步骤"),
            Map.entry("algorithmSteps", "核心步骤"),
            Map.entry("mechanisms", "关键机制"),
            Map.entry("keyMechanisms", "关键机制"),
            Map.entry("concepts", "核心概念"),
            Map.entry("coreConcepts", "核心概念"),
            Map.entry("pipeline", "处理流程"),
            Map.entry("process", "处理流程"));

    /** 这些属性属于内部引用或已由子节点承载，不直接写入报告补充信息 */
    private static final Set<String> SKIPPED_ATTRIBUTE_KEYS = Set.of(
            "datasetKeys", "metricKeys", "methodKeys", "upstreamKeys", "downstreamKeys",
            "moduleKey", "moduleKeys", "key", "nodeKey", "parentKey",
            "composition", "workflow", "modules", "components");

    /** 批注归属板块匹配时忽略的高频通用词 */
    private static final Set<String> ANNOTATION_STOP_WORDS = Set.of(
            "研究", "方法", "实验", "结果", "分析", "论文", "模型", "数据", "提出", "进行",
            "通过", "以及", "我们", "本文", "问题", "相关", "基于", "一种", "可以", "用于",
            "采用", "使用", "其中", "不同", "主要", "这个", "那个", "说明", "表明", "发现",
            "结论", "背景", "设计", "内容", "过程", "方面", "具有", "一个", "the", "and",
            "for", "with", "that", "this", "from", "are", "was", "were", "has", "have",
            "been", "into", "using");

    private final PaperMapper paperMapper;
    private final PaperChunkMapper paperChunkMapper;
    private final PaperSummaryMapper paperSummaryMapper;
    private final PaperService paperService;
    private final TaskService taskService;
    private final ModelClient modelClient;
    private final PromptTemplates promptTemplates;
    private final ModelProperties modelProperties;
    private final AnalysisReportService reportService;
    private final EffectiveModelResolver modelResolver;
    private final MemoryContextService memoryContextService;
    private final AgentRunService agentRunService;
    private final PaperGraphReviewService paperGraphReviewService;
    private final AnnotationService annotationService;
    private final com.researchos.crosspaper.CrossPaperReportService crossPaperReportService;

    public LiteratureAnalysisService(PaperMapper paperMapper, PaperChunkMapper paperChunkMapper,
                                     PaperSummaryMapper paperSummaryMapper, PaperService paperService,
                                     TaskService taskService, ModelClient modelClient,
                                     PromptTemplates promptTemplates, ModelProperties modelProperties,
                                     AnalysisReportService reportService,
                                     EffectiveModelResolver modelResolver,
                                     MemoryContextService memoryContextService,
                                     AgentRunService agentRunService,
                                     PaperGraphReviewService paperGraphReviewService,
                                     AnnotationService annotationService,
                                     com.researchos.crosspaper.CrossPaperReportService crossPaperReportService) {
        this.paperMapper = paperMapper;
        this.paperChunkMapper = paperChunkMapper;
        this.paperSummaryMapper = paperSummaryMapper;
        this.paperService = paperService;
        this.taskService = taskService;
        this.modelClient = modelClient;
        this.promptTemplates = promptTemplates;
        this.modelProperties = modelProperties;
        this.reportService = reportService;
        this.modelResolver = modelResolver;
        this.memoryContextService = memoryContextService;
        this.agentRunService = agentRunService;
        this.paperGraphReviewService = paperGraphReviewService;
        this.annotationService = annotationService;
        this.crossPaperReportService = crossPaperReportService;
    }

    /**
     * 发起结构化摘要（异步任务）。
     */
    public TaskRecord requestSummary(Long paperId, Long userId, String roleCode) {
        Paper paper = paperService.requireAccessible(paperId, userId, roleCode);
        if (!"COMPLETED".equals(paper.getParseStatus())) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "文献尚未解析完成，暂不能生成摘要");
        }
        Long modelProfileId = modelResolver.resolveProfileId(userId, null, null, null);
        return taskService.createSummaryTask(userId, paperId, modelProfileId);
    }

    public SummaryResponse latest(Long paperId, Long userId, String roleCode) {
        paperService.requireAccessible(paperId, userId, roleCode);
        PaperSummary summary = findLatest(paperId, TYPE_STRUCTURED);
        if (summary == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "该文献还没有生成摘要");
        }
        return new SummaryResponse(summary.getId(), summary.getPaperId(), summary.getSummaryType(),
                parseContent(summary.getContent()), summary.getModelName(), summary.getVersion(),
                summary.getStatus(), summary.getCreatedAt());
    }

    /**
     * 任务执行入口：返回最终落库状态与摘要编号（COMPLETED / PARTIAL）。
     */
    public SummaryTaskResult generateSummaryForTask(Long paperId, Long userId, Long modelProfileId) {
        return generateSummaryForTask(paperId, userId, modelProfileId, null, null);
    }

    /**
     * 任务执行入口：返回最终落库状态与摘要编号（COMPLETED / PARTIAL）。
     * 文档动作按策略只注入回答偏好与科研偏好，运行记录只保存使用的记忆 ID。
     */
    public SummaryTaskResult generateSummaryForTask(Long paperId, Long userId, Long modelProfileId,
                                                    Long projectId, Long taskId) {
        Paper paper = paperMapper.selectById(paperId);
        if (paper == null || (paper.getDeleted() != null && paper.getDeleted() != 0L)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "文献不存在或已删除");
        }
        EffectiveModelResolver.ResolvedModel model =
                modelResolver.resolveSnapshot(userId, modelProfileId);
        log.info("摘要生成使用模型 paperId={} profileId={} modelName={} billSource={}",
                paperId, model.profileId(), model.modelName(), model.billSource());
        MemoryInjection memory = memoryContextService.assemble(userId, projectId, "SUMMARIZE");
        if (taskId != null && !memory.memoryIds().isEmpty()) {
            AgentRun run = agentRunService.findByTaskId(taskId);
            if (run != null) {
                agentRunService.saveMemoryIds(run.getId(), memory.memoryIds());
            }
        }
        String memoryBlock = memory.block().isBlank() ? "" : memory.block() + "\n";
        String context = buildPaperContext(paper, MAX_CONTEXT_CHARS);
        String userPrompt = "标题：" + safe(paper.getTitle()) + "\n"
                + "作者：" + safe(paper.getAuthors()) + "\n"
                + "摘要：" + safe(paper.getAbstractText()) + "\n"
                + memoryBlock
                + "正文（含物理页标记）：\n" + context;

        ModelCallContext.open(userId, null, null, "SUMMARIZE");
        String raw;
        Map<String, Object> parsed;
        try {
            raw = model.client().complete(promptTemplates.summary(), userPrompt);
            parsed = tryParseJson(raw);
            if (parsed == null || !parsed.keySet().containsAll(REQUIRED_SUMMARY_FIELDS)) {
                // 重试一次，尽量拿到合法 JSON
                raw = model.client().complete(promptTemplates.summary(), userPrompt);
                parsed = tryParseJson(raw);
            }
        } finally {
            ModelCallContext.clear();
        }
        if (parsed != null && parsed.keySet().containsAll(REQUIRED_SUMMARY_FIELDS)) {
            Long summaryId = insertSummary(paperId, TYPE_STRUCTURED, JsonUtils.toJson(parsed),
                    "COMPLETED", userId, model.modelName(), modelProfileId);
            return new SummaryTaskResult("COMPLETED", summaryId);
        }
        Map<String, Object> fallback = new LinkedHashMap<>();
        fallback.put("rawText", raw);
        fallback.put("notice", "模型输出不是合法结构化 JSON，已保留原文供人工修正");
        Long summaryId = insertSummary(paperId, TYPE_STRUCTURED, JsonUtils.toJson(fallback),
                "PARTIAL", userId, model.modelName(), modelProfileId);
        log.warn("摘要输出不合法，已降级为 PARTIAL paperId={}", paperId);
        return new SummaryTaskResult("PARTIAL", summaryId);
    }

    /**
     * 多文献比较。请求少于 2 篇直接拒绝；因权限或未解析被排除的文献会在响应中列出。
     */
    public CompareResponse compare(List<Long> paperIds, Long userId, String roleCode) {
        List<Long> distinct = new ArrayList<>(new LinkedHashSet<>(paperIds == null ? List.of() : paperIds));
        if (distinct.size() < 2) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "至少选择 2 篇文献进行比较");
        }
        if (distinct.size() > 4) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "一次最多比较 4 篇文献");
        }

        List<CompareResponse.ExcludedPaper> excluded = new ArrayList<>();
        List<Long> includedIds = new ArrayList<>();
        Map<Long, String> titles = new LinkedHashMap<>();
        StringBuilder contextBuilder = new StringBuilder();

        for (Long paperId : distinct) {
            try {
                Paper paper = paperService.requireAccessible(paperId, userId, roleCode);
                if (!"COMPLETED".equals(paper.getParseStatus())) {
                    excluded.add(new CompareResponse.ExcludedPaper(paperId, "文献尚未解析完成"));
                    continue;
                }
                includedIds.add(paperId);
                titles.put(paperId, paper.getTitle());
                contextBuilder.append("\n=== 文献 ").append(paperId).append(" ===\n")
                        .append("标题：").append(safe(paper.getTitle())).append('\n');
                if (paper.getPublicationYear() != null) {
                    contextBuilder.append("年份：").append(paper.getPublicationYear()).append('\n');
                }
                contextBuilder.append("摘要：").append(truncate(safe(paper.getAbstractText()), 800)).append('\n')
                        .append(buildPaperContext(paper, COMPARE_CONTEXT_CHARS)).append('\n');
            } catch (BusinessException ex) {
                excluded.add(new CompareResponse.ExcludedPaper(paperId, "无权访问或文献不存在"));
            }
        }

        if (includedIds.size() < 2) {
            return new CompareResponse(includedIds, excluded, null, modelLabel(), "INSUFFICIENT");
        }

        String userPrompt = "参与比较的文献 ID：" + includedIds + "\n" + contextBuilder;
        ModelCallContext.open(userId, null, null, "SUMMARIZE");
        String raw;
        Map<String, Object> parsed;
        try {
            raw = modelClient.complete(promptTemplates.compare(), userPrompt);
            parsed = tryParseJson(raw);
            if (parsed == null || !parsed.containsKey("dimensions")) {
                raw = modelClient.complete(promptTemplates.compare(), userPrompt);
                parsed = tryParseJson(raw);
            }
        } finally {
            ModelCallContext.clear();
        }
        if (parsed != null && parsed.containsKey("dimensions")) {
            return new CompareResponse(includedIds, excluded, parsed, modelLabel(), "COMPLETED");
        }
        Map<String, Object> fallback = new LinkedHashMap<>();
        fallback.put("rawText", raw);
        fallback.put("notice", "模型输出不是合法结构化 JSON，已保留原文供人工查看");
        return new CompareResponse(includedIds, excluded, fallback, modelLabel(), "PARTIAL");
    }

    /**
     * 分析报告页面主动生成报告：单篇文献分析或多文献比较，直接归档为报告，不再由摘要/比较链路自动生成。
     */
    public ReportResponse generateReport(Long projectId, String reportType, List<Long> paperIds,
                                         Long userId, String roleCode) {
        String type = reportType == null ? "" : reportType.trim().toUpperCase();
        List<Long> distinct = new ArrayList<>(new LinkedHashSet<>(
                paperIds == null ? List.of() : paperIds));
        return switch (type) {
            case "PAPER_ANALYSIS" -> generateSingleReport(projectId, distinct, userId, roleCode);
            case "PAPER_COMPARE" -> generateCompareReport(projectId, distinct, userId, roleCode);
            default -> throw new BusinessException(ResultCode.PARAM_INVALID,
                    "不支持的报告类型：" + reportType);
        };
    }

    private ReportResponse generateSingleReport(Long projectId, List<Long> paperIds,
                                                Long userId, String roleCode) {
        if (paperIds.size() != 1) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                    "单篇文献分析只能选择 1 篇文献");
        }
        Long paperId = paperIds.get(0);
        Paper paper = paperService.requireAccessibleInProject(projectId, paperId, userId, roleCode);
        // 单篇报告不再重新分析论文正文，直接使用已生成的知识图谱和当前用户的阅读批注
        PaperGraphDetailResponse graph =
                paperGraphReviewService.getFormal(projectId, paperId, userId, roleCode);
        if (graph == null) {
            graph = paperGraphReviewService.latestDraft(projectId, paperId, userId, roleCode);
        }
        if (graph == null) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                    "当前论文尚未生成知识图谱，请先生成图谱后再生成报告");
        }
        if (graph.nodes() == null || graph.nodes().isEmpty()) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                    "当前论文知识图谱暂无节点，无法生成报告");
        }
        List<AnnotationResponse> annotations =
                annotationService.list(paperId, null, null, null, null, userId, roleCode);
        Map<String, Object> content = buildGraphAndAnnotationContent(paper, graph, annotations);
        AnalysisReport saved = reportService.saveAuto(userId, projectId, "PAPER_ANALYSIS",
                "《" + safe(paper.getTitle()) + "》知识图谱与阅读批注报告",
                List.of(paperId), content, "知识图谱 + 阅读批注");
        return reportService.get(saved.getId(), userId);
    }

    /**
     * 将单篇论文的知识图谱与阅读批注整理为可直接阅读的报告正文：
     * 研究背景（研究问题）、研究方法、实验设计、论文结论四个部分，
     * 每部分由概述、要点和与内容相关的阅读批注组成。
     */
    private Map<String, Object> buildGraphAndAnnotationContent(Paper paper,
                                                               PaperGraphDetailResponse graph,
                                                               List<AnnotationResponse> annotations) {
        Map<String, Object> content = new LinkedHashMap<>();
        content.put("paperTitle", safe(paper.getTitle()));
        if (!"FORMAL".equalsIgnoreCase(graph.scope())) {
            content.put("graphNotice", "当前正式图谱尚未生成，本报告基于最新草稿图谱生成");
        }

        List<PaperGraphDetailResponse.NodeItem> nodes =
                graph.nodes() == null ? List.of() : graph.nodes();
        List<PaperGraphDetailResponse.EvidenceItem> evidenceList =
                graph.evidence() == null ? List.of() : graph.evidence();

        Map<Long, List<PaperGraphDetailResponse.NodeItem>> childrenByParent = new LinkedHashMap<>();
        for (PaperGraphDetailResponse.NodeItem node : nodes) {
            if (node.parentId() != null) {
                childrenByParent.computeIfAbsent(node.parentId(), key -> new ArrayList<>()).add(node);
            }
        }
        Comparator<PaperGraphDetailResponse.NodeItem> nodeOrder = Comparator
                .comparingInt(PaperGraphDetailResponse.NodeItem::sortOrder)
                .thenComparing(PaperGraphDetailResponse.NodeItem::id);
        childrenByParent.values().forEach(list -> list.sort(nodeOrder));

        Map<Long, List<PaperGraphDetailResponse.EvidenceItem>> evidenceByNode = new LinkedHashMap<>();
        for (PaperGraphDetailResponse.EvidenceItem evidence : evidenceList) {
            if (evidence.nodeId() != null) {
                evidenceByNode.computeIfAbsent(evidence.nodeId(), key -> new ArrayList<>())
                        .add(evidence);
            }
        }

        Map<String, Object> background = buildBoardSection(
                PaperGraphSchema.BOARD_BACKGROUND, "本节梳理的研究背景与问题主要涉及：",
                nodes, childrenByParent, evidenceByNode);
        Map<String, Object> methods = buildBoardSection(
                PaperGraphSchema.BOARD_METHOD, "本节梳理的研究方法主要包括：",
                nodes, childrenByParent, evidenceByNode);
        ExperimentSections experimentSections = buildExperimentSections(
                nodes, childrenByParent, evidenceByNode);

        List<Map<String, Object>> annotationItems = buildAnnotationItems(annotations);
        List<Map<String, Object>> moreAnnotations = distributeAnnotations(
                List.of(background, methods, experimentSections.designSection(),
                        experimentSections.conclusionSection()),
                annotationItems);

        content.put("researchBackground", background);
        content.put("researchMethods", methods);
        content.put("experimentalDesign", experimentSections.designSection());
        content.put("paperConclusions", experimentSections.conclusionSection());
        if (!moreAnnotations.isEmpty()) {
            content.put("extraAnnotations", moreAnnotations);
        }
        return content;
    }

    /** 实验结果板块拆分出的「实验设计」与「论文结论」两部分 */
    private record ExperimentSections(Map<String, Object> designSection,
                                      Map<String, Object> conclusionSection) {
    }

    private Map<String, Object> buildBoardSection(
            String boardCode,
            String fallbackPrefix,
            List<PaperGraphDetailResponse.NodeItem> nodes,
            Map<Long, List<PaperGraphDetailResponse.NodeItem>> childrenByParent,
            Map<Long, List<PaperGraphDetailResponse.EvidenceItem>> evidenceByNode) {
        PaperGraphDetailResponse.NodeItem boardNode = findBoardNode(nodes, boardCode);
        List<PaperGraphDetailResponse.NodeItem> children = boardNode != null
                ? childrenByParent.getOrDefault(boardNode.id(), List.of())
                : nodes.stream()
                        .filter(node -> boardCode.equalsIgnoreCase(node.board())
                                && node.parentId() == null
                                && !PaperGraphSchema.TYPE_BOARD.equalsIgnoreCase(node.knowledgeType())
                                && !PaperGraphSchema.TYPE_PAPER.equalsIgnoreCase(node.knowledgeType()))
                        .toList();
        List<Map<String, Object>> points = new ArrayList<>();
        Set<Long> visiting = new LinkedHashSet<>();
        for (PaperGraphDetailResponse.NodeItem child : children) {
            points.add(toReportPoint(child, childrenByParent, evidenceByNode, Set.of(), visiting));
        }
        Map<String, Object> section = new LinkedHashMap<>();
        String overview = boardNode == null ? null : joinNonBlank(boardNode.summary(), boardNode.content());
        if (!notBlank(overview)) {
            overview = deriveOverview(fallbackPrefix, points);
        }
        if (notBlank(overview)) {
            section.put("overview", overview);
        }
        section.put("points", points);
        return section;
    }

    /**
     * 实验设计收集实验、数据集与评价指标；论文结论汇总研究结论、实验发现、局限与未来方向。
     */
    private ExperimentSections buildExperimentSections(
            List<PaperGraphDetailResponse.NodeItem> nodes,
            Map<Long, List<PaperGraphDetailResponse.NodeItem>> childrenByParent,
            Map<Long, List<PaperGraphDetailResponse.EvidenceItem>> evidenceByNode) {
        PaperGraphDetailResponse.NodeItem experimentBoard =
                findBoardNode(nodes, PaperGraphSchema.BOARD_EXPERIMENT);
        PaperGraphDetailResponse.NodeItem limitationBoard =
                findBoardNode(nodes, PaperGraphSchema.BOARD_LIMITATION);

        List<Map<String, Object>> designPoints = new ArrayList<>();
        List<Map<String, Object>> conclusionPoints = new ArrayList<>();
        List<Map<String, Object>> findingPoints = new ArrayList<>();
        Set<Long> visiting = new LinkedHashSet<>();
        List<PaperGraphDetailResponse.NodeItem> experimentChildren = experimentBoard == null
                ? List.of() : childrenByParent.getOrDefault(experimentBoard.id(), List.of());
        for (PaperGraphDetailResponse.NodeItem child : experimentChildren) {
            String type = upper(child.knowledgeType());
            if (PaperGraphSchema.TYPE_CONCLUSION.equals(type)) {
                conclusionPoints.add(toReportPoint(child, childrenByParent, evidenceByNode, Set.of(), visiting));
                continue;
            }
            if (PaperGraphSchema.TYPE_FINDING.equals(type)) {
                findingPoints.add(toReportPoint(child, childrenByParent, evidenceByNode, Set.of(), visiting));
                continue;
            }
            if (PaperGraphSchema.TYPE_EXPERIMENT.equals(type)) {
                for (PaperGraphDetailResponse.NodeItem grand :
                        childrenByParent.getOrDefault(child.id(), List.of())) {
                    if (PaperGraphSchema.TYPE_FINDING.equals(upper(grand.knowledgeType()))) {
                        Map<String, Object> finding = toReportPoint(grand, childrenByParent,
                                evidenceByNode, Set.of(), visiting);
                        prependDetail(finding, "所属实验：" + safe(child.title()));
                        findingPoints.add(finding);
                    }
                }
                designPoints.add(toReportPoint(child, childrenByParent, evidenceByNode,
                        Set.of(PaperGraphSchema.TYPE_FINDING), visiting));
                continue;
            }
            designPoints.add(toReportPoint(child, childrenByParent, evidenceByNode, Set.of(), visiting));
        }

        List<Map<String, Object>> limitationPoints = new ArrayList<>();
        if (limitationBoard != null) {
            for (PaperGraphDetailResponse.NodeItem child :
                    childrenByParent.getOrDefault(limitationBoard.id(), List.of())) {
                limitationPoints.add(toReportPoint(child, childrenByParent, evidenceByNode,
                        Set.of(), visiting));
            }
        }

        Map<String, Object> designSection = new LinkedHashMap<>();
        String designOverview = experimentBoard == null
                ? null : joinNonBlank(experimentBoard.summary(), experimentBoard.content());
        if (!notBlank(designOverview)) {
            designOverview = deriveOverview("论文围绕以下实验设计与验证展开：", designPoints);
        }
        if (notBlank(designOverview)) {
            designSection.put("overview", designOverview);
        }
        designSection.put("points", designPoints);

        List<Map<String, Object>> allConclusionPoints = new ArrayList<>();
        allConclusionPoints.addAll(conclusionPoints);
        allConclusionPoints.addAll(findingPoints);
        allConclusionPoints.addAll(limitationPoints);
        Map<String, Object> conclusionSection = new LinkedHashMap<>();
        String conclusionOverview = deriveOverview(
                "论文的主要结论、实验发现与局限展望包括：", allConclusionPoints);
        if (notBlank(conclusionOverview)) {
            conclusionSection.put("overview", conclusionOverview);
        }
        conclusionSection.put("points", allConclusionPoints);
        return new ExperimentSections(designSection, conclusionSection);
    }

    private PaperGraphDetailResponse.NodeItem findBoardNode(
            List<PaperGraphDetailResponse.NodeItem> nodes, String boardCode) {
        return nodes.stream()
                .filter(node -> PaperGraphSchema.TYPE_BOARD.equalsIgnoreCase(node.knowledgeType())
                        && boardCode.equalsIgnoreCase(node.board()))
                .findFirst()
                .orElse(null);
    }

    private Map<String, Object> toReportPoint(
            PaperGraphDetailResponse.NodeItem node,
            Map<Long, List<PaperGraphDetailResponse.NodeItem>> childrenByParent,
            Map<Long, List<PaperGraphDetailResponse.EvidenceItem>> evidenceByNode,
            Set<String> excludedChildTypes,
            Set<Long> visiting) {
        Map<String, Object> point = new LinkedHashMap<>();
        point.put("title", safe(node.title()));
        if (notBlank(node.knowledgeType())) {
            point.put("knowledgeType", knowledgeTypeLabel(node.knowledgeType()));
        }
        if (notBlank(node.claimNature())) {
            point.put("claimNature", claimNatureLabel(node.claimNature()));
        }
        if (notBlank(node.methodNature())) {
            point.put("methodNature", methodNatureLabel(node.methodNature()));
        }
        String text = joinDistinctText(node.summary(), node.content());
        if (text != null) {
            point.put("text", text);
        }
        List<String> details = formatNodeDetails(node.attributes());
        if (!details.isEmpty()) {
            point.put("details", details);
        }
        List<Map<String, Object>> evidences = toReportEvidence(
                evidenceByNode.getOrDefault(node.id(), List.of()));
        if (!evidences.isEmpty()) {
            point.put("evidenceItems", evidences);
        }
        if (visiting.add(node.id())) {
            List<PaperGraphDetailResponse.NodeItem> children = childrenByParent
                    .getOrDefault(node.id(), List.of()).stream()
                    .filter(child -> !excludedChildTypes.contains(upper(child.knowledgeType())))
                    .toList();
            if (!children.isEmpty()) {
                List<Map<String, Object>> childPoints = new ArrayList<>();
                for (PaperGraphDetailResponse.NodeItem child : children) {
                    childPoints.add(toReportPoint(child, childrenByParent, evidenceByNode,
                            excludedChildTypes, visiting));
                }
                point.put("children", childPoints);
            }
            visiting.remove(node.id());
        }
        return point;
    }

    private List<Map<String, Object>> buildAnnotationItems(List<AnnotationResponse> annotations) {
        List<Map<String, Object>> items = new ArrayList<>();
        for (AnnotationResponse annotation : annotations) {
            Map<String, Object> item = new LinkedHashMap<>();
            if (annotation.pageNumber() != null) {
                item.put("pageNumber", annotation.pageNumber());
            }
            if (notBlank(annotation.quote())) {
                item.put("quote", annotation.quote());
            }
            if (notBlank(annotation.comment())) {
                item.put("comment", annotation.comment());
            }
            if (item.containsKey("quote") || item.containsKey("comment")) {
                items.add(item);
            }
        }
        return items;
    }

    /**
     * 按批注摘录与批注内容同各部分正文的词语重合度，将阅读批注归入最相关的部分；
     * 无法判断归属的批注单独保留，避免错误挂载。
     */
    private List<Map<String, Object>> distributeAnnotations(
            List<Map<String, Object>> sections, List<Map<String, Object>> annotationItems) {
        List<Set<String>> sectionTokens = new ArrayList<>();
        for (Map<String, Object> section : sections) {
            sectionTokens.add(tokenize(collectReportText(section)));
        }
        List<Map<String, Object>> unmatched = new ArrayList<>();
        for (Map<String, Object> annotation : annotationItems) {
            Set<String> tokens = tokenize(safe(textOf(annotation, "quote"))
                    + " " + safe(textOf(annotation, "comment")));
            int bestIndex = -1;
            int bestScore = 0;
            for (int i = 0; i < sectionTokens.size(); i++) {
                int score = 0;
                for (String token : tokens) {
                    if (sectionTokens.get(i).contains(token)) {
                        score++;
                    }
                }
                if (score > bestScore) {
                    bestScore = score;
                    bestIndex = i;
                }
            }
            if (bestIndex >= 0 && bestScore > 0) {
                Map<String, Object> target = sections.get(bestIndex);
                @SuppressWarnings("unchecked")
                List<Map<String, Object>> attached = (List<Map<String, Object>>) target
                        .computeIfAbsent("annotations", key -> new ArrayList<Map<String, Object>>());
                attached.add(annotation);
            } else {
                unmatched.add(annotation);
            }
        }
        return unmatched;
    }

    private String collectReportText(Object value) {
        StringBuilder builder = new StringBuilder();
        collectReportText(value, builder);
        return builder.toString();
    }

    private void collectReportText(Object value, StringBuilder builder) {
        if (value == null) {
            return;
        }
        if (value instanceof String text) {
            builder.append(' ').append(text);
        } else if (value instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                String key = String.valueOf(entry.getKey());
                if ("annotations".equals(key) || "evidenceNature".equals(key)
                        || "evidenceLevel".equals(key) || "claimNature".equals(key)
                        || "methodNature".equals(key) || "knowledgeType".equals(key)) {
                    continue;
                }
                collectReportText(entry.getValue(), builder);
            }
        } else if (value instanceof List<?> list) {
            for (Object item : list) {
                collectReportText(item, builder);
            }
        }
    }

    private Set<String> tokenize(String text) {
        Set<String> tokens = new HashSet<>();
        if (!notBlank(text)) {
            return tokens;
        }
        String lower = text.toLowerCase(Locale.ROOT);
        StringBuilder word = new StringBuilder();
        char previousHan = 0;
        for (int i = 0; i < lower.length(); i++) {
            char current = lower.charAt(i);
            if (Character.UnicodeScript.of(current) == Character.UnicodeScript.HAN) {
                flushWordToken(word, tokens);
                if (previousHan != 0) {
                    addToken(tokens, "" + previousHan + current);
                }
                previousHan = current;
            } else if (Character.isLetterOrDigit(current)) {
                previousHan = 0;
                word.append(current);
            } else {
                previousHan = 0;
                flushWordToken(word, tokens);
            }
        }
        flushWordToken(word, tokens);
        return tokens;
    }

    private void flushWordToken(StringBuilder word, Set<String> tokens) {
        if (word.length() >= 2) {
            addToken(tokens, word.toString());
        }
        word.setLength(0);
    }

    private void addToken(Set<String> tokens, String token) {
        if (!ANNOTATION_STOP_WORDS.contains(token)) {
            tokens.add(token);
        }
    }

    private String deriveOverview(String prefix, List<Map<String, Object>> points) {
        if (points.isEmpty()) {
            return null;
        }
        List<String> titles = new ArrayList<>();
        for (Map<String, Object> point : points) {
            String title = textOf(point, "title");
            if (notBlank(title)) {
                titles.add(title.trim());
            }
            if (titles.size() >= 4) {
                break;
            }
        }
        if (titles.isEmpty()) {
            return null;
        }
        String suffix = points.size() > titles.size() ? " 等。" : "。";
        return prefix + String.join("、", titles) + suffix;
    }

    private void prependDetail(Map<String, Object> point, String detail) {
        List<String> details = new ArrayList<>();
        details.add(detail);
        Object existing = point.get("details");
        if (existing instanceof List<?> list) {
            for (Object item : list) {
                if (item != null && notBlank(String.valueOf(item))) {
                    details.add(String.valueOf(item));
                }
            }
        }
        point.put("details", details);
    }

    private List<String> formatNodeDetails(Map<String, Object> attributes) {
        List<String> details = new ArrayList<>();
        if (attributes == null || attributes.isEmpty()) {
            return details;
        }
        for (Map.Entry<String, Object> entry : attributes.entrySet()) {
            String key = entry.getKey();
            Object value = entry.getValue();
            if (key == null || value == null || SKIPPED_ATTRIBUTE_KEYS.contains(key)
                    || key.endsWith("Keys")) {
                continue;
            }
            if ("results".equals(key)) {
                appendResultDetails(details, value);
                continue;
            }
            String label = attributeLabel(key);
            if (label == null) {
                continue;
            }
            String formatted = formatAttributeValue(value);
            if (notBlank(formatted)) {
                details.add(label + "：" + formatted);
            }
        }
        return details;
    }

    private String attributeLabel(String key) {
        String label = ATTRIBUTE_LABELS.get(key);
        if (label != null) {
            return label;
        }
        return key.chars().anyMatch(ch -> Character.UnicodeScript.of(ch) == Character.UnicodeScript.HAN)
                ? key : null;
    }

    private String formatAttributeValue(Object value) {
        if (value == null) {
            return "";
        }
        if (value instanceof String || value instanceof Number || value instanceof Boolean) {
            return String.valueOf(value).trim();
        }
        if (value instanceof List<?> list) {
            List<String> parts = new ArrayList<>();
            for (Object item : list) {
                String text = formatAttributeValue(item);
                if (notBlank(text)) {
                    parts.add(text);
                }
            }
            return String.join("；", parts);
        }
        if (value instanceof Map<?, ?> map) {
            String title = firstText(map, "title", "name", "step", "label", "concept", "operation");
            String description = firstText(map, "description", "detail", "content", "note",
                    "role", "purpose", "application");
            if (notBlank(title) && notBlank(description)) {
                return title + "：" + description;
            }
            if (notBlank(title)) {
                return title;
            }
            if (notBlank(description)) {
                return description;
            }
            List<String> parts = new ArrayList<>();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                String key = String.valueOf(entry.getKey());
                if (SKIPPED_ATTRIBUTE_KEYS.contains(key) || key.endsWith("Keys")) {
                    continue;
                }
                String label = attributeLabel(key);
                if (label == null) {
                    continue;
                }
                String text = formatAttributeValue(entry.getValue());
                if (notBlank(text)) {
                    parts.add(label + "：" + text);
                }
            }
            return String.join("；", parts);
        }
        return String.valueOf(value).trim();
    }

    private void appendResultDetails(List<String> details, Object value) {
        if (value instanceof List<?> list) {
            for (Object raw : list) {
                if (raw instanceof Map<?, ?> row) {
                    String line = formatResultRow(row);
                    if (notBlank(line)) {
                        details.add("关键结果：" + line);
                    }
                } else {
                    String text = formatAttributeValue(raw);
                    if (notBlank(text)) {
                        details.add("关键结果：" + text);
                    }
                }
            }
            return;
        }
        String text = formatAttributeValue(value);
        if (notBlank(text)) {
            details.add("关键结果：" + text);
        }
    }

    private String formatResultRow(Map<?, ?> row) {
        String dataset = firstText(row, "datasetName");
        String metric = firstText(row, "metricName");
        String method = firstText(row, "method", "methodName");
        String result = firstText(row, "value", "score", "result");
        String baseline = firstText(row, "baseline", "baselineValue");
        String comparison = firstText(row, "comparison", "note");
        StringBuilder builder = new StringBuilder();
        List<String> labels = new ArrayList<>();
        if (notBlank(dataset)) {
            labels.add(dataset);
        }
        if (notBlank(metric)) {
            labels.add(metric);
        }
        if (!labels.isEmpty()) {
            builder.append(String.join(" · ", labels)).append("：");
        }
        builder.append(notBlank(method) ? method : "方法未说明");
        if (notBlank(result)) {
            builder.append(" 达到 ").append(result);
        }
        List<String> extra = new ArrayList<>();
        if (notBlank(baseline)) {
            extra.add("对照 " + baseline);
        }
        if (notBlank(comparison)) {
            extra.add(comparison);
        }
        if (!extra.isEmpty()) {
            builder.append("（").append(String.join("；", extra)).append("）");
        }
        return builder.toString();
    }

    private String firstText(Map<?, ?> map, String... keys) {
        for (String key : keys) {
            String text = textOf(map, key);
            if (notBlank(text)) {
                return text;
            }
        }
        return "";
    }

    private String textOf(Map<?, ?> map, String key) {
        Object value = map.get(key);
        if (value == null) {
            return "";
        }
        String text = formatAttributeValue(value);
        return text == null ? "" : text;
    }

    private String joinDistinctText(String summary, String content) {
        boolean hasSummary = notBlank(summary);
        boolean hasContent = notBlank(content);
        if (hasSummary && hasContent) {
            String summaryText = summary.trim();
            String contentText = content.trim();
            return contentText.contains(summaryText) ? contentText : summaryText + "\n" + contentText;
        }
        if (hasContent) {
            return content.trim();
        }
        return hasSummary ? summary.trim() : null;
    }

    private String upper(String value) {
        return value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
    }

    private List<Map<String, Object>> toReportEvidence(
            List<PaperGraphDetailResponse.EvidenceItem> evidences) {
        List<Map<String, Object>> result = new ArrayList<>();
        for (PaperGraphDetailResponse.EvidenceItem evidence : evidences) {
            Map<String, Object> item = new LinkedHashMap<>();
            if (evidence.pageNumber() != null) {
                item.put("pageNumber", evidence.pageNumber());
            }
            if (notBlank(evidence.section())) {
                item.put("section", evidence.section());
            }
            if (notBlank(evidence.evidenceNature())) {
                item.put("evidenceNature", evidenceNatureLabel(evidence.evidenceNature()));
            }
            if (notBlank(evidence.evidenceText())) {
                item.put("evidenceText", evidence.evidenceText());
            }
            if (notBlank(evidence.reasoning())) {
                item.put("reasoning", evidence.reasoning());
            }
            if (notBlank(evidence.evidenceLevel())) {
                item.put("evidenceLevel", evidenceLevelLabel(evidence.evidenceLevel()));
            }
            result.add(item);
        }
        return result;
    }

    private String joinNonBlank(String left, String right) {
        boolean hasLeft = notBlank(left);
        boolean hasRight = notBlank(right);
        if (hasLeft && hasRight) {
            return left.trim() + "\n" + right.trim();
        }
        if (hasLeft) {
            return left.trim();
        }
        return hasRight ? right.trim() : null;
    }

    private String knowledgeTypeLabel(String raw) {
        if (!notBlank(raw)) {
            return "";
        }
        return switch (raw.trim().toUpperCase(Locale.ROOT)) {
            case "PAPER" -> "论文";
            case "BOARD" -> "一级板块";
            case "BACKGROUND" -> "领域背景";
            case "PROBLEM" -> "现有问题";
            case "MOTIVATION" -> "研究动机";
            case "THEORY" -> "理论基础";
            case "CONCEPT" -> "核心概念";
            case "THEORY_APPLICATION" -> "理论应用";
            case "EXISTING_METHOD" -> "已有方法";
            case "METHOD" -> "研究方法";
            case "MODEL" -> "模型";
            case "MODEL_MODULE" -> "模型模块";
            case "ALGORITHM" -> "算法";
            case "ALGORITHM_STEP" -> "算法步骤";
            case "MECHANISM" -> "关键机制";
            case "DATA_PROCESSING" -> "数据处理";
            case "DATA_OPERATION" -> "数据处理操作";
            case "IMPROVEMENT" -> "创新与改进";
            case "EXPERIMENT" -> "实验";
            case "DATASET" -> "数据集";
            case "METRIC" -> "评价指标";
            case "FINDING" -> "实验发现";
            case "CONCLUSION" -> "研究结论";
            case "LIMITATION" -> "不足与局限";
            case "FUTURE_DIRECTION" -> "未来研究方向";
            default -> raw;
        };
    }

    private String claimNatureLabel(String raw) {
        if (!notBlank(raw)) {
            return "";
        }
        return switch (raw.trim().toUpperCase(Locale.ROOT)) {
            case PaperGraphSchema.CLAIM_AUTHOR -> "作者明确陈述";
            case PaperGraphSchema.CLAIM_AI -> "AI 分析";
            default -> raw;
        };
    }

    private String methodNatureLabel(String raw) {
        if (!notBlank(raw)) {
            return "";
        }
        return switch (raw.trim().toUpperCase(Locale.ROOT)) {
            case PaperGraphSchema.METHOD_ORIGINAL -> "原创提出";
            case PaperGraphSchema.METHOD_IMPROVED -> "改进已有";
            case PaperGraphSchema.METHOD_ADOPTED -> "直接采用";
            case PaperGraphSchema.METHOD_REFERENCED -> "参考借鉴";
            default -> raw;
        };
    }

    private String evidenceNatureLabel(String raw) {
        if (!notBlank(raw)) {
            return "";
        }
        return switch (raw.trim().toUpperCase(Locale.ROOT)) {
            case PaperGraphSchema.EVIDENCE_DIRECT -> "直接证据";
            case PaperGraphSchema.EVIDENCE_INFERRED -> "推理证据";
            default -> raw;
        };
    }

    private String evidenceLevelLabel(String raw) {
        if (!notBlank(raw)) {
            return "";
        }
        return switch (raw.trim().toUpperCase(Locale.ROOT)) {
            case PaperGraphSchema.LEVEL_SUPPORTED -> "有证据支持";
            case PaperGraphSchema.LEVEL_TO_VERIFY -> "待进一步验证";
            default -> raw;
        };
    }

    private ReportResponse generateCompareReport(Long projectId, List<Long> paperIds,
                                                 Long userId, String roleCode) {
        if (paperIds.size() < 2) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                    "至少选择 2 篇文献进行比较");
        }
        if (paperIds.size() > 4) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                    "一次最多比较 4 篇文献");
        }
        // 多文献比较报告只使用所选论文的正式知识图谱与跨论文关联索引，不再读取全文分块重新分析
        return crossPaperReportService.generate(projectId, paperIds, userId, roleCode);
    }

    /**
     * 拼接文献上下文：带物理页标记的分块文本，控制总长度避免超出模型上下文。
     */
    private String buildPaperContext(Paper paper, int maxChars) {
        List<PaperChunk> chunks = paperChunkMapper.selectList(new LambdaQueryWrapper<PaperChunk>()
                .eq(PaperChunk::getPaperId, paper.getId())
                .eq(PaperChunk::getDeleted, 0L)
                .orderByAsc(PaperChunk::getChunkIndex)
                .last("LIMIT " + MAX_CHUNKS));
        StringBuilder builder = new StringBuilder();
        int lastPage = -1;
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
        if (builder.length() > maxChars) {
            return builder.substring(0, maxChars);
        }
        return builder.toString();
    }

    /**
     * 供知识抽取复用的上下文构建入口。
     */
    public String contextForPaper(Long paperId, int maxChars) {
        Paper paper = paperMapper.selectById(paperId);
        if (paper == null || (paper.getDeleted() != null && paper.getDeleted() != 0L)) {
            return "";
        }
        return buildPaperContext(paper, maxChars);
    }

    private PaperSummary findLatest(Long paperId, String summaryType) {
        List<PaperSummary> rows = paperSummaryMapper.selectList(new LambdaQueryWrapper<PaperSummary>()
                .eq(PaperSummary::getPaperId, paperId)
                .eq(PaperSummary::getSummaryType, summaryType)
                .eq(PaperSummary::getDeleted, 0L)
                .orderByDesc(PaperSummary::getVersion)
                .last("LIMIT 1"));
        return rows.isEmpty() ? null : rows.get(0);
    }

    private Long insertSummary(Long paperId, String summaryType, String contentJson,
                               String status, Long userId, String modelName,
                               Long modelProfileId) {
        PaperSummary latest = findLatest(paperId, summaryType);
        int nextVersion = latest == null || latest.getVersion() == null ? 1 : latest.getVersion() + 1;

        PaperSummary summary = new PaperSummary();
        summary.setPaperId(paperId);
        summary.setSummaryType(summaryType);
        summary.setContent(contentJson);
        summary.setModelName(modelName);
        summary.setModelProfileId(modelProfileId);
        summary.setVersion(nextVersion);
        summary.setStatus(status);
        summary.setCreatedBy(userId);
        paperSummaryMapper.insert(summary);
        return summary.getId();
    }

    /**
     * 从模型输出中提取 JSON 对象：容忍包裹 markdown 代码块或前后说明文字。
     */
    private Map<String, Object> tryParseJson(String raw) {
        if (raw == null) {
            return null;
        }
        int start = raw.indexOf('{');
        int end = raw.lastIndexOf('}');
        if (start < 0 || end <= start) {
            return null;
        }
        String json = raw.substring(start, end + 1);
        Map<?, ?> map = JsonUtils.fromJson(json, Map.class);
        if (map == null) {
            return null;
        }
        Map<String, Object> normalized = new LinkedHashMap<>();
        map.forEach((key, value) -> normalized.put(String.valueOf(key), value));
        return normalized;
    }

    private Object parseContent(String content) {
        Map<?, ?> map = JsonUtils.fromJson(content, Map.class);
        return map == null ? content : map;
    }

    private boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }

    private String safe(String value) {
        return value == null ? "" : value;
    }

    private String truncate(String value, int max) {
        if (value == null) {
            return "";
        }
        return value.length() > max ? value.substring(0, max) : value;
    }

    /**
     * 记录实际生效的模型标识：Mock 模式必须显式标注，避免演示时被误认为真实模型输出。
     */
    private String modelLabel() {
        return "mock".equalsIgnoreCase(modelProperties.getProvider())
                ? "mock(离线)" : modelProperties.getChatModel();
    }

    /** 摘要任务结果：状态用于任务提示，摘要编号用于回写 Agent 运行产物 */
    public record SummaryTaskResult(String status, Long summaryId) {
    }
}
