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

    public LiteratureAnalysisService(PaperMapper paperMapper, PaperChunkMapper paperChunkMapper,
                                     PaperSummaryMapper paperSummaryMapper, PaperService paperService,
                                     TaskService taskService, ModelClient modelClient,
                                     PromptTemplates promptTemplates, ModelProperties modelProperties,
                                     AnalysisReportService reportService,
                                     EffectiveModelResolver modelResolver,
                                     MemoryContextService memoryContextService,
                                     AgentRunService agentRunService,
                                     PaperGraphReviewService paperGraphReviewService,
                                     AnnotationService annotationService) {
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
                annotationService.list(paperId, null, userId, roleCode);
        Map<String, Object> content = buildGraphAndAnnotationContent(paper, graph, annotations);
        AnalysisReport saved = reportService.saveAuto(userId, projectId, "PAPER_ANALYSIS",
                "《" + safe(paper.getTitle()) + "》知识图谱与阅读批注报告",
                List.of(paperId), content, "知识图谱 + 阅读批注");
        return reportService.get(saved.getId(), userId);
    }

    /**
     * 将单篇论文的知识图谱（四大板块、节点层级、证据、语义关联）与阅读批注整理为结构化报告内容。
     */
    private Map<String, Object> buildGraphAndAnnotationContent(Paper paper,
                                                               PaperGraphDetailResponse graph,
                                                               List<AnnotationResponse> annotations) {
        Map<String, Object> content = new LinkedHashMap<>();
        content.put("paperTitle", safe(paper.getTitle()));

        Map<String, Object> graphInfo = new LinkedHashMap<>();
        boolean formal = "FORMAL".equalsIgnoreCase(graph.scope());
        graphInfo.put("graphScope", formal ? "正式图谱" : "草稿图谱");
        graphInfo.put("graphRevision", graph.revision());
        if (graph.updatedAt() != null) {
            graphInfo.put("graphUpdatedAt", graph.updatedAt().toString());
        }
        graphInfo.put("nodeCount", graph.nodeCount());
        graphInfo.put("relationCount", graph.relationCount());
        graphInfo.put("evidenceCount", graph.evidenceCount());
        graphInfo.put("annotationCount", annotations.size());
        if (!formal) {
            graphInfo.put("graphNotice", "当前正式图谱尚未生成，本报告基于最新草稿图谱生成");
        }
        content.put("graphInfo", graphInfo);

        List<PaperGraphDetailResponse.NodeItem> nodes =
                graph.nodes() == null ? List.of() : graph.nodes();
        List<PaperGraphDetailResponse.RelationItem> relations =
                graph.relations() == null ? List.of() : graph.relations();
        List<PaperGraphDetailResponse.EvidenceItem> evidenceList =
                graph.evidence() == null ? List.of() : graph.evidence();

        Map<Long, PaperGraphDetailResponse.NodeItem> nodeById = new LinkedHashMap<>();
        Map<Long, List<PaperGraphDetailResponse.NodeItem>> childrenByParent = new LinkedHashMap<>();
        for (PaperGraphDetailResponse.NodeItem node : nodes) {
            nodeById.put(node.id(), node);
            if (node.parentId() != null) {
                childrenByParent.computeIfAbsent(node.parentId(), key -> new ArrayList<>()).add(node);
            }
        }
        Comparator<PaperGraphDetailResponse.NodeItem> nodeOrder = Comparator
                .comparingInt(PaperGraphDetailResponse.NodeItem::sortOrder)
                .thenComparing(PaperGraphDetailResponse.NodeItem::id);
        childrenByParent.values().forEach(list -> list.sort(nodeOrder));

        Map<Long, List<PaperGraphDetailResponse.EvidenceItem>> evidenceByNode = new LinkedHashMap<>();
        Map<Long, List<PaperGraphDetailResponse.EvidenceItem>> evidenceByRelation = new LinkedHashMap<>();
        for (PaperGraphDetailResponse.EvidenceItem evidence : evidenceList) {
            if (evidence.nodeId() != null) {
                evidenceByNode.computeIfAbsent(evidence.nodeId(), key -> new ArrayList<>())
                        .add(evidence);
            }
            if (evidence.relationId() != null) {
                evidenceByRelation.computeIfAbsent(evidence.relationId(), key -> new ArrayList<>())
                        .add(evidence);
            }
        }

        Map<String, String> boardSections = new LinkedHashMap<>();
        boardSections.put(PaperGraphSchema.BOARD_BACKGROUND, "researchBackground");
        boardSections.put(PaperGraphSchema.BOARD_METHOD, "researchMethods");
        boardSections.put(PaperGraphSchema.BOARD_EXPERIMENT, "experimentalResults");
        boardSections.put(PaperGraphSchema.BOARD_LIMITATION, "limitationsAndFuture");
        for (Map.Entry<String, String> entry : boardSections.entrySet()) {
            String boardCode = entry.getKey();
            PaperGraphDetailResponse.NodeItem boardNode = nodes.stream()
                    .filter(node -> PaperGraphSchema.TYPE_BOARD.equalsIgnoreCase(node.knowledgeType())
                            && boardCode.equalsIgnoreCase(node.board()))
                    .findFirst()
                    .orElse(null);
            Map<String, Object> section = new LinkedHashMap<>();
            PaperGraphSchema.BoardDefinition definition = PaperGraphSchema.board(boardCode);
            section.put("boardTitle", boardNode != null && notBlank(boardNode.title())
                    ? boardNode.title()
                    : definition == null ? boardCode : definition.label());
            if (boardNode != null) {
                String overview = joinNonBlank(boardNode.summary(), boardNode.content());
                if (overview != null) {
                    section.put("boardSummary", overview);
                }
                List<Map<String, Object>> items = new ArrayList<>();
                for (PaperGraphDetailResponse.NodeItem child :
                        childrenByParent.getOrDefault(boardNode.id(), List.of())) {
                    items.add(toReportNode(child, childrenByParent, evidenceByNode,
                            new LinkedHashSet<>()));
                }
                section.put("items", items);
            } else {
                section.put("items", List.of());
            }
            content.put(entry.getValue(), section);
        }

        List<Map<String, Object>> relationItems = new ArrayList<>();
        for (PaperGraphDetailResponse.RelationItem relation : relations) {
            if (!"SEMANTIC".equalsIgnoreCase(relation.relationKind())) {
                continue;
            }
            Map<String, Object> item = new LinkedHashMap<>();
            PaperGraphDetailResponse.NodeItem source = nodeById.get(relation.sourceNodeId());
            PaperGraphDetailResponse.NodeItem target = nodeById.get(relation.targetNodeId());
            item.put("sourceNode", source == null
                    ? "节点 " + relation.sourceNodeId() : safe(source.title()));
            item.put("targetNode", target == null
                    ? "节点 " + relation.targetNodeId() : safe(target.title()));
            item.put("relationType", notBlank(relation.label())
                    ? relation.label() : relation.relationType());
            if (notBlank(relation.description())) {
                item.put("relationDescription", relation.description());
            }
            if (notBlank(relation.evidenceNature())) {
                item.put("evidenceNature", evidenceNatureLabel(relation.evidenceNature()));
            }
            List<Map<String, Object>> relationEvidences = toReportEvidence(
                    evidenceByRelation.getOrDefault(relation.id(), List.of()));
            if (!relationEvidences.isEmpty()) {
                item.put("evidenceItems", relationEvidences);
            }
            relationItems.add(item);
        }
        content.put("semanticRelations", relationItems);

        List<Map<String, Object>> annotationItems = new ArrayList<>();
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
            if (notBlank(annotation.color())) {
                item.put("color", annotation.color());
            }
            annotationItems.add(item);
        }
        content.put("annotations", annotationItems);
        return content;
    }

    private Map<String, Object> toReportNode(
            PaperGraphDetailResponse.NodeItem node,
            Map<Long, List<PaperGraphDetailResponse.NodeItem>> childrenByParent,
            Map<Long, List<PaperGraphDetailResponse.EvidenceItem>> evidenceByNode,
            Set<Long> visiting) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("title", safe(node.title()));
        if (notBlank(node.knowledgeType())) {
            item.put("knowledgeType", knowledgeTypeLabel(node.knowledgeType()));
        }
        if (notBlank(node.claimNature())) {
            item.put("claimNature", claimNatureLabel(node.claimNature()));
        }
        if (notBlank(node.methodNature())) {
            item.put("methodNature", methodNatureLabel(node.methodNature()));
        }
        if (notBlank(node.summary())) {
            item.put("summary", node.summary());
        }
        if (notBlank(node.content())) {
            item.put("content", node.content());
        }
        if (node.attributes() != null && !node.attributes().isEmpty()) {
            item.put("experimentData", node.attributes());
        }
        List<Map<String, Object>> evidences = toReportEvidence(
                evidenceByNode.getOrDefault(node.id(), List.of()));
        if (!evidences.isEmpty()) {
            item.put("evidenceItems", evidences);
        }
        if (node.needsConfirmation()) {
            item.put("needsConfirmation", "待确认");
        }
        if (visiting.add(node.id())) {
            List<PaperGraphDetailResponse.NodeItem> children =
                    childrenByParent.getOrDefault(node.id(), List.of());
            if (!children.isEmpty()) {
                List<Map<String, Object>> childItems = new ArrayList<>();
                for (PaperGraphDetailResponse.NodeItem child : children) {
                    childItems.add(toReportNode(child, childrenByParent, evidenceByNode, visiting));
                }
                item.put("children", childItems);
            }
            visiting.remove(node.id());
        }
        return item;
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

        Map<Long, String> titles = new LinkedHashMap<>();
        StringBuilder contextBuilder = new StringBuilder();
        for (Long paperId : paperIds) {
            Paper paper = paperService.requireAccessibleInProject(projectId, paperId,
                    userId, roleCode);
            if (!"COMPLETED".equals(paper.getParseStatus())) {
                throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                        "文献《" + safe(paper.getTitle()) + "》尚未解析完成，请取消选择后再生成");
            }
            titles.put(paperId, paper.getTitle());
            contextBuilder.append("\n=== 文献 ").append(paperId).append(" ===\n")
                    .append("标题：").append(safe(paper.getTitle())).append('\n');
            if (paper.getPublicationYear() != null) {
                contextBuilder.append("年份：").append(paper.getPublicationYear()).append('\n');
            }
            contextBuilder.append("摘要：").append(truncate(safe(paper.getAbstractText()), 800))
                    .append('\n')
                    .append(buildPaperContext(paper, COMPARE_CONTEXT_CHARS)).append('\n');
        }

        EffectiveModelResolver.ResolvedModel model =
                modelResolver.resolve(userId, null, projectId, null);
        String userPrompt = "参与比较的文献 ID：" + paperIds + "\n" + contextBuilder;
        ModelCallContext.open(userId, null, null, "SUMMARIZE");
        String raw;
        Map<String, Object> parsed;
        try {
            raw = model.client().complete(promptTemplates.compare(), userPrompt);
            parsed = tryParseJson(raw);
            if (parsed == null || !parsed.containsKey("dimensions")) {
                raw = model.client().complete(promptTemplates.compare(), userPrompt);
                parsed = tryParseJson(raw);
            }
        } finally {
            ModelCallContext.clear();
        }

        Object content;
        if (parsed != null && parsed.containsKey("dimensions")) {
            content = parsed;
        } else {
            Map<String, Object> fallback = new LinkedHashMap<>();
            fallback.put("rawText", raw);
            fallback.put("notice", "模型输出不是合法结构化 JSON，已保留原文供人工查看");
            content = fallback;
        }
        String joined = paperIds.stream()
                .map(id -> "《" + safe(titles.get(id)) + "》")
                .reduce((left, right) -> left + "、" + right)
                .orElse("多篇文献");
        AnalysisReport saved = reportService.saveAuto(userId, projectId, "PAPER_COMPARE",
                "多文献比较：" + joined, paperIds, content, model.modelName());
        return reportService.get(saved.getId(), userId);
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
