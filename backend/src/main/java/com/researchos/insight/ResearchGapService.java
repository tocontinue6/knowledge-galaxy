package com.researchos.insight;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.researchos.audit.AuditService;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.common.util.JsonUtils;
import com.researchos.correction.AiCorrectionHistoryService;
import com.researchos.correction.dto.CorrectionHistoryResponse;
import com.researchos.insight.dto.GapEvidence;
import com.researchos.insight.dto.ResearchGapCreateRequest;
import com.researchos.insight.dto.ResearchGapResponse;
import com.researchos.insight.dto.ResearchGapUpdateRequest;
import com.researchos.insight.mapper.ResearchGapMapper;
import com.researchos.knowledge.KnowledgeItem;
import com.researchos.knowledge.mapper.KnowledgeItemMapper;
import com.researchos.literature.Paper;
import com.researchos.literature.PaperSummary;
import com.researchos.literature.ProjectPaper;
import com.researchos.literature.mapper.PaperMapper;
import com.researchos.literature.mapper.PaperSummaryMapper;
import com.researchos.literature.mapper.ProjectPaperMapper;
import com.researchos.model.ModelClient;
import com.researchos.model.ModelProperties;
import com.researchos.model.PromptTemplates;
import com.researchos.papergraph.PaperGraphFormal;
import com.researchos.papergraph.PaperGraphFormalEvidence;
import com.researchos.papergraph.PaperGraphFormalNode;
import com.researchos.papergraph.PaperGraphSchema;
import com.researchos.papergraph.mapper.PaperGraphFormalEvidenceMapper;
import com.researchos.papergraph.mapper.PaperGraphFormalMapper;
import com.researchos.papergraph.mapper.PaperGraphFormalNodeMapper;
import com.researchos.project.ProjectAccessGuard;
import com.researchos.quota.QuotaService;
import com.researchos.researchrelation.ResearchRelationService;
import com.researchos.researchrelation.dto.ReportResearchRelation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 前沿科研空白分析：以项目内已审核知识与文献摘要为证据，调用模型产出候选空白。
 * 模型结果默认 PENDING，用户确认后才进入已确认列表；证据必须能落到项目内文献。
 */
@Service
public class ResearchGapService {

    private static final Logger log = LoggerFactory.getLogger(ResearchGapService.class);
    private static final Set<String> GAP_TYPES = Set.of("RESEARCH_GAP", "HYPOTHESIS", "DIRECTION");
    private static final Set<String> STATUSES = Set.of("PENDING", "APPROVED", "REJECTED", "ARCHIVED");
    private static final int KNOWLEDGE_LIMIT = 30;
    private static final int PAPER_LIMIT = 30;
    private static final int MAX_GAPS = 5;
    private static final int CONTENT_PREVIEW = 200;
    private static final int FORMAL_GRAPH_NODES_PER_SECTION = 12;
    private static final int FORMAL_GRAPH_EVIDENCE_PER_NODE = 2;
    private static final int FORMAL_GRAPH_PREVIEW = 240;
    private static final int FORMAL_GRAPH_EVIDENCE_PREVIEW = 220;
    private static final String FORMAL_STATUS_ACTIVE = "ACTIVE";
    private static final String CLAIM_AI_ANALYSIS = "AI_ANALYSIS";
    private static final String ORIGIN_AUTHOR = "AUTHOR_EXPLICIT";
    private static final String ORIGIN_AI = "AI_INFERENCE";
    private static final BigDecimal SINGLE_PAPER_MAX_CONFIDENCE = new BigDecimal("0.500");

    private static final List<String> BACKGROUND_NODE_TYPES = List.of(
            PaperGraphSchema.TYPE_BACKGROUND, PaperGraphSchema.TYPE_PROBLEM,
            PaperGraphSchema.TYPE_MOTIVATION);
    private static final List<String> METHOD_NODE_TYPES = List.of(
            PaperGraphSchema.TYPE_THEORY, PaperGraphSchema.TYPE_CONCEPT,
            PaperGraphSchema.TYPE_THEORY_APPLICATION, PaperGraphSchema.TYPE_EXISTING_METHOD,
            PaperGraphSchema.TYPE_METHOD, PaperGraphSchema.TYPE_MODEL,
            PaperGraphSchema.TYPE_MODEL_MODULE, PaperGraphSchema.TYPE_ALGORITHM,
            PaperGraphSchema.TYPE_ALGORITHM_STEP, PaperGraphSchema.TYPE_MECHANISM,
            PaperGraphSchema.TYPE_DATA_PROCESSING, PaperGraphSchema.TYPE_DATA_OPERATION,
            PaperGraphSchema.TYPE_IMPROVEMENT);
    private static final List<String> EXPERIMENT_NODE_TYPES = List.of(
            PaperGraphSchema.TYPE_EXPERIMENT, PaperGraphSchema.TYPE_DATASET,
            PaperGraphSchema.TYPE_METRIC, PaperGraphSchema.TYPE_FINDING,
            PaperGraphSchema.TYPE_CONCLUSION);
    private static final List<String> LIMITATION_NODE_TYPES = List.of(
            PaperGraphSchema.TYPE_LIMITATION, PaperGraphSchema.TYPE_FUTURE_DIRECTION);
    private static final List<String> ALL_FORMAL_NODE_TYPES = buildAllFormalNodeTypes();

    private static List<String> buildAllFormalNodeTypes() {
        List<String> all = new ArrayList<>();
        all.addAll(BACKGROUND_NODE_TYPES);
        all.addAll(METHOD_NODE_TYPES);
        all.addAll(EXPERIMENT_NODE_TYPES);
        all.addAll(LIMITATION_NODE_TYPES);
        return List.copyOf(all);
    }

    private final ResearchGapMapper gapMapper;
    private final KnowledgeItemMapper knowledgeItemMapper;
    private final PaperMapper paperMapper;
    private final PaperSummaryMapper paperSummaryMapper;
    private final ProjectPaperMapper projectPaperMapper;
    private final ProjectAccessGuard accessGuard;
    private final ModelClient modelClient;
    private final ModelProperties modelProperties;
    private final PromptTemplates promptTemplates;
    private final AuditService auditService;
    private final QuotaService quotaService;
    private final AiCorrectionHistoryService correctionHistoryService;
    private final PaperGraphFormalMapper paperGraphFormalMapper;
    private final PaperGraphFormalNodeMapper paperGraphFormalNodeMapper;
    private final PaperGraphFormalEvidenceMapper paperGraphFormalEvidenceMapper;
    private final ResearchRelationService researchRelationService;

    public ResearchGapService(ResearchGapMapper gapMapper, KnowledgeItemMapper knowledgeItemMapper,
                              PaperMapper paperMapper, PaperSummaryMapper paperSummaryMapper,
                              ProjectPaperMapper projectPaperMapper, ProjectAccessGuard accessGuard,
                              ModelClient modelClient, ModelProperties modelProperties,
                              PromptTemplates promptTemplates, AuditService auditService,
                              QuotaService quotaService,
                              AiCorrectionHistoryService correctionHistoryService,
                              PaperGraphFormalMapper paperGraphFormalMapper,
                              PaperGraphFormalNodeMapper paperGraphFormalNodeMapper,
                              PaperGraphFormalEvidenceMapper paperGraphFormalEvidenceMapper,
                              ResearchRelationService researchRelationService) {
        this.gapMapper = gapMapper;
        this.knowledgeItemMapper = knowledgeItemMapper;
        this.paperMapper = paperMapper;
        this.paperSummaryMapper = paperSummaryMapper;
        this.projectPaperMapper = projectPaperMapper;
        this.accessGuard = accessGuard;
        this.modelClient = modelClient;
        this.modelProperties = modelProperties;
        this.promptTemplates = promptTemplates;
        this.auditService = auditService;
        this.quotaService = quotaService;
        this.correctionHistoryService = correctionHistoryService;
        this.paperGraphFormalMapper = paperGraphFormalMapper;
        this.paperGraphFormalNodeMapper = paperGraphFormalNodeMapper;
        this.paperGraphFormalEvidenceMapper = paperGraphFormalEvidenceMapper;
        this.researchRelationService = researchRelationService;
    }

    private record KnownEvidence(Integer pageNumber, String evidenceText) {
    }

    private record FormalGraphSummary(Long paperId, String paperTitle, Integer revision,
                                      List<String> lines, List<KnownEvidence> knownEvidences) {
    }

    public List<ResearchGapResponse> list(Long projectId, Long userId, String roleCode, String status) {
        accessGuard.require(projectId, userId, roleCode);
        return gapMapper.selectList(new LambdaQueryWrapper<ResearchGap>()
                        .eq(ResearchGap::getProjectId, projectId)
                        .eq(ResearchGap::getDeleted, 0L)
                        .eq(status != null && !status.isBlank(), ResearchGap::getStatus, status)
                        .orderByDesc(ResearchGap::getId))
                .stream().map(this::toResponse).toList();
    }

    public ResearchGapResponse get(Long gapId, Long userId, String roleCode) {
        return toResponse(requireGap(gapId, userId, roleCode));
    }

    /**
     * 运行空白分析：同步执行，返回本次新生成的候选空白。
     */
    @Transactional(rollbackFor = Exception.class)
    public List<ResearchGapResponse> analyze(Long projectId, Long userId, String roleCode) {
        accessGuard.require(projectId, userId, roleCode);
        List<KnowledgeItem> knowledge = knowledgeItemMapper.selectList(new LambdaQueryWrapper<KnowledgeItem>()
                .eq(KnowledgeItem::getProjectId, projectId)
                .eq(KnowledgeItem::getDeleted, 0L)
                .eq(KnowledgeItem::getReviewStatus, "APPROVED")
                .orderByDesc(KnowledgeItem::getId)
                .last("LIMIT " + KNOWLEDGE_LIMIT));
        List<ProjectPaper> links = projectPaperMapper.selectList(new LambdaQueryWrapper<ProjectPaper>()
                .eq(ProjectPaper::getProjectId, projectId)
                .eq(ProjectPaper::getDeleted, 0L)
                .orderByDesc(ProjectPaper::getId)
                .last("LIMIT " + PAPER_LIMIT));
        List<Long> paperIds = links.stream().map(ProjectPaper::getPaperId).distinct().toList();
        if (knowledge.size() < 2 && paperIds.isEmpty()) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                    "项目资料不足：请先上传并解析文献，或审核至少 2 条知识后再分析");
        }
        quotaService.consume(userId, "RESEARCH_GAP_ANALYZE", 2, "科研空白分析");
        Long totalProjectPapers = projectPaperMapper.selectCount(new LambdaQueryWrapper<ProjectPaper>()
                .eq(ProjectPaper::getProjectId, projectId)
                .eq(ProjectPaper::getDeleted, 0L));
        Map<Long, Paper> paperMap = loadPapers(paperIds);
        List<FormalGraphSummary> formalGraphs = loadFormalGraphs(projectId, paperMap);
        Map<Long, List<KnownEvidence>> knownEvidenceByPaper = new HashMap<>();
        for (FormalGraphSummary formal : formalGraphs) {
            if (formal.paperId() != null && !formal.knownEvidences().isEmpty()) {
                knownEvidenceByPaper.computeIfAbsent(formal.paperId(), key -> new ArrayList<>())
                        .addAll(formal.knownEvidences());
            }
        }
        List<ReportResearchRelation> researchRelations =
                researchRelationService.listEffectiveRelationsForReport(projectId, paperIds);
        boolean singlePaperScope = paperMap.size() < 2;
        int totalPaperCount = totalProjectPapers == null ? paperMap.size() : totalProjectPapers.intValue();
        String coverageNote = "本次分析覆盖项目文献 " + paperMap.size() + "/" + totalPaperCount
                + " 篇，其中 " + formalGraphs.size() + " 篇具有正式图谱、"
                + researchRelations.size() + " 条有效研究关系；结论仅基于当前项目材料，不代表整个领域研究现状。";
        String userPrompt = buildPrompt(knowledge, paperMap, formalGraphs, researchRelations, coverageNote);

        String raw;
        try {
            raw = modelClient.complete(promptTemplates.researchGap(), userPrompt);
        } catch (BusinessException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw new BusinessException(ResultCode.MODEL_CALL_FAILED, "模型调用失败，请稍后重试");
        }
        List<Map<String, Object>> candidates = parseGaps(raw);
        Set<String> existingTitles = new HashSet<>();
        gapMapper.selectList(new LambdaQueryWrapper<ResearchGap>()
                        .eq(ResearchGap::getProjectId, projectId)
                        .eq(ResearchGap::getDeleted, 0L))
                .forEach(gap -> existingTitles.add(gap.getTitle()));

        List<ResearchGapResponse> created = new ArrayList<>();
        for (Map<String, Object> node : candidates) {
            String title = truncate(stringValue(node.get("title")), 255);
            String description = stringValue(node.get("description"));
            if (title == null || description == null || existingTitles.contains(title)) {
                continue;
            }
            String gapType = normalizeType(stringValue(node.get("gapType")));
            BigDecimal confidence = toConfidence(node.get("confidence"));
            if (singlePaperScope) {
                if ("RESEARCH_GAP".equals(gapType)) {
                    gapType = "DIRECTION";
                }
                if (confidence != null && confidence.compareTo(SINGLE_PAPER_MAX_CONFIDENCE) > 0) {
                    confidence = SINGLE_PAPER_MAX_CONFIDENCE;
                }
            }
            ResearchGap gap = new ResearchGap();
            gap.setProjectId(projectId);
            gap.setTitle(title);
            gap.setDescription(description);
            gap.setGapType(gapType);
            gap.setRationale(truncate(stringValue(node.get("rationale")), 2000));
            gap.setFeasibility(truncate(stringValue(node.get("feasibility")), 2000));
            gap.setPotentialValue(truncate(stringValue(node.get("potentialValue")), 2000));
            gap.setConfidence(confidence);
            List<GapEvidence> evidence = parseEvidence(node.get("evidence"), paperMap.keySet(),
                    knownEvidenceByPaper);
            gap.setOrigin(normalizeOrigin(stringValue(node.get("origin"))));
            String modelEvidenceNote = trimToNull(stringValue(node.get("evidenceNote")));
            StringBuilder noteBuilder = new StringBuilder();
            if (evidence.isEmpty()) {
                noteBuilder.append("证据不足：未提供可定位到项目文献的证据。");
            }
            if (modelEvidenceNote != null) {
                if (noteBuilder.length() > 0) {
                    noteBuilder.append(' ');
                }
                noteBuilder.append(modelEvidenceNote);
            }
            if (noteBuilder.length() > 0) {
                noteBuilder.append(' ');
            }
            noteBuilder.append(coverageNote);
            gap.setEvidenceNote(truncate(noteBuilder.toString(), 1000));
            gap.setStatus("PENDING");
            gap.setEvidence(JsonUtils.toJson(evidence));
            gap.setModelName(modelProperties.getChatModel());
            gap.setCreatedBy(userId);
            gap.setUpdatedBy(userId);
            gapMapper.insert(gap);
            existingTitles.add(title);
            created.add(toResponse(gap));
            if (created.size() >= MAX_GAPS) {
                break;
            }
        }
        log.info("科研空白分析完成 projectId={} created={} approvedKnowledge={} papers={} formalGraphs={}",
                projectId, created.size(), knowledge.size(), paperMap.size(), formalGraphs.size());
        auditService.record(userId, "RESEARCH_GAP_ANALYZE", "PROJECT", projectId,
                Map.of("created", created.size()));
        return created;
    }

    public ResearchGapResponse create(Long projectId, Long userId, String roleCode,
                                      ResearchGapCreateRequest request) {
        accessGuard.require(projectId, userId, roleCode);
        ResearchGap gap = new ResearchGap();
        gap.setProjectId(projectId);
        gap.setTitle(request.title().trim());
        gap.setDescription(request.description().trim());
        gap.setGapType(normalizeType(request.gapType()));
        gap.setRationale(request.rationale());
        gap.setFeasibility(request.feasibility());
        gap.setPotentialValue(request.potentialValue());
        gap.setStatus("APPROVED");
        gap.setEvidence(request.evidence() == null ? null : JsonUtils.toJson(request.evidence()));
        gap.setCreatedBy(userId);
        gap.setUpdatedBy(userId);
        gapMapper.insert(gap);
        return toResponse(gap);
    }

    public ResearchGapResponse update(Long gapId, Long userId, String roleCode,
                                      ResearchGapUpdateRequest request) {
        ResearchGap before = requireGap(gapId, userId, roleCode);
        ResearchGap patch = new ResearchGap();
        patch.setId(gapId);
        if (request.title() != null && !request.title().isBlank()) {
            patch.setTitle(request.title().trim());
        }
        if (request.description() != null && !request.description().isBlank()) {
            patch.setDescription(request.description().trim());
        }
        if (request.gapType() != null && !request.gapType().isBlank()) {
            patch.setGapType(normalizeType(request.gapType()));
        }
        patch.setRationale(request.rationale());
        patch.setFeasibility(request.feasibility());
        patch.setPotentialValue(request.potentialValue());
        String note = trimToNull(request.correctionNote());
        String historyNote = note == null ? "手动纠错" : truncate(note, 500);
        patch.setCorrectedFlag(1);
        patch.setCorrectedBy(userId);
        patch.setCorrectedAt(LocalDateTime.now());
        patch.setCorrectionNote(historyNote);
        patch.setUpdatedBy(userId);
        gapMapper.updateById(patch);
        ResearchGap after = gapMapper.selectById(gapId);
        correctionHistoryService.record(AiCorrectionHistoryService.RESOURCE_GAP, gapId,
                after.getProjectId(), snapshot(before), snapshot(after), historyNote, userId);
        auditService.record(userId, "RESEARCH_GAP_CORRECT", "RESEARCH_GAP", gapId,
                Map.of("note", historyNote));
        return toResponse(after);
    }

    public List<CorrectionHistoryResponse> history(Long gapId, Long userId, String roleCode) {
        requireGap(gapId, userId, roleCode);
        return correctionHistoryService.list(AiCorrectionHistoryService.RESOURCE_GAP, gapId);
    }

    public void delete(Long gapId, Long userId, String roleCode) {
        requireGap(gapId, userId, roleCode);
        ResearchGap patch = new ResearchGap();
        patch.setId(gapId);
        patch.setDeleted(gapId);
        patch.setUpdatedBy(userId);
        gapMapper.updateById(patch);
    }

    public ResearchGapResponse review(Long gapId, Long userId, String roleCode,
                                      String status, String note) {
        ResearchGap gap = requireGap(gapId, userId, roleCode);
        if (!STATUSES.contains(status)) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "不支持的审核状态：" + status);
        }
        if ("REJECTED".equals(status) && (note == null || note.isBlank())) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "驳回必须填写原因");
        }
        if (!"PENDING".equals(gap.getStatus()) && !"ARCHIVED".equals(status)) {
            throw new BusinessException(ResultCode.STATE_CONFLICT, "只有待审核空白可以审核");
        }
        ResearchGap patch = new ResearchGap();
        patch.setId(gapId);
        patch.setStatus(status);
        patch.setReviewedBy(userId);
        patch.setReviewedAt(LocalDateTime.now());
        patch.setReviewNote(note);
        patch.setUpdatedBy(userId);
        gapMapper.updateById(patch);
        auditService.record(userId, "RESEARCH_GAP_" + status, "RESEARCH_GAP", gapId,
                Map.of("note", note == null ? "" : note));
        return toResponse(gapMapper.selectById(gapId));
    }

    private String buildPrompt(List<KnowledgeItem> knowledge, Map<Long, Paper> paperMap,
                               List<FormalGraphSummary> formalGraphs,
                               List<ReportResearchRelation> researchRelations,
                               String coverageNote) {
        StringBuilder builder = new StringBuilder();
        builder.append("分析范围与覆盖提示：").append(coverageNote).append("\n\n");
        builder.append("项目已审核知识：\n");
        if (knowledge.isEmpty()) {
            builder.append("（暂无已审核知识）\n");
        }
        for (KnowledgeItem item : knowledge) {
            builder.append("- [").append(item.getKnowledgeType()).append("] ")
                    .append(safe(item.getTitle())).append("：")
                    .append(truncate(safe(item.getContent()).replaceAll("\\s+", " "), CONTENT_PREVIEW))
                    .append('\n');
        }
        builder.append("\n文献与结构化摘要（paperId 用于证据定位）：\n");
        if (paperMap.isEmpty()) {
            builder.append("（暂无项目文献）\n");
        }
        Map<Long, String> summaries = latestSummaries(paperMap.keySet());
        for (Paper paper : paperMap.values()) {
            builder.append("paperId=").append(paper.getId())
                    .append(" | 标题=").append(safe(paper.getTitle()));
            if (paper.getPublicationYear() != null) {
                builder.append(" | 年份=").append(paper.getPublicationYear());
            }
            String summary = summaries.get(paper.getId());
            if (summary != null) {
                builder.append(" | 摘要=").append(truncate(summary.replaceAll("\\s+", " "), 800));
            } else if (paper.getAbstractText() != null) {
                builder.append(" | 摘要=").append(truncate(paper.getAbstractText().replaceAll("\\s+", " "), 500));
            }
            builder.append('\n');
        }
        builder.append("\n正式论文图谱（四大板块节选，含原文证据与页码；仅可依据以下内容归纳）：\n");
        if (formalGraphs.isEmpty()) {
            builder.append("（暂无已审核通过的正式论文图谱）\n");
        }
        for (FormalGraphSummary formal : formalGraphs) {
            builder.append("paperId=").append(formal.paperId())
                    .append(" | 论文=").append(safe(formal.paperTitle()))
                    .append(" | 正式图谱修订=").append(formal.revision() == null ? 1 : formal.revision())
                    .append('\n');
            for (String line : formal.lines()) {
                builder.append(line).append('\n');
            }
            builder.append('\n');
        }
        builder.append("\n已保存的重要研究关系（仅有效、非过期、双方证据充分且未驳回的关系；用于方法演进与共同问题分析）：\n");
        if (researchRelations.isEmpty()) {
            builder.append("（项目文献之间暂无已保存且有效的跨论文研究关系）\n");
        }
        for (ReportResearchRelation relation : researchRelations) {
            builder.append("- 核心论文 paperId=").append(relation.corePaperId())
                    .append("《").append(safe(relation.corePaperTitle())).append("》 ↔ 关联论文 paperId=")
                    .append(relation.relatedPaperId()).append("《").append(safe(relation.relatedPaperTitle()))
                    .append("》 | 关系类型=").append(safe(relation.relationLabel()))
                    .append("（").append(safe(relation.relationType())).append("）");
            if (relation.mainlineNodeTitle() != null && !relation.mainlineNodeTitle().isBlank()) {
                builder.append(" | 对应方法节点=").append(relation.mainlineNodeTitle());
            }
            builder.append(" | 置信度=").append(relationConfidenceLabel(relation.confidence()))
                    .append(" | 确认状态=").append(relationConfirmLabel(relation.confirmStatus())).append('\n');
            if (relation.coreObject() != null && !relation.coreObject().isBlank()) {
                builder.append("  核心论文侧对象：").append(trimAndCollapse(relation.coreObject(), 180)).append('\n');
            }
            if (relation.relatedObject() != null && !relation.relatedObject().isBlank()) {
                builder.append("  关联论文侧对象：").append(trimAndCollapse(relation.relatedObject(), 180)).append('\n');
            }
            if (relation.explanation() != null && !relation.explanation().isBlank()) {
                builder.append("  关系说明：").append(trimAndCollapse(relation.explanation(), 240)).append('\n');
            }
            appendRelationEvidence(builder, "核心论文证据", relation.corePaperId(),
                    relation.corePage(), relation.coreEvidence());
            appendRelationEvidence(builder, "关联论文证据", relation.relatedPaperId(),
                    relation.relatedPage(), relation.relatedEvidence());
        }
        builder.append("\n分析边界：只能依据以上项目文献、正式图谱节点与已保存研究关系归纳；"
                + "不得把本项目现有材料中未见直接表述为整个领域无人研究；"
                + "证据不足或文献覆盖不足时必须在 evidenceNote 与 rationale 中明确提示待进一步检索或验证。\n");
        return builder.toString();
    }

    private void appendRelationEvidence(StringBuilder builder, String label, Long paperId,
                                        Integer page, String evidence) {
        if (evidence == null || evidence.isBlank()) {
            return;
        }
        builder.append("  ").append(label).append("[paperId=").append(paperId).append(" | ");
        builder.append(page == null ? "页码未知" : "第" + page + "页");
        builder.append("]：").append(trimAndCollapse(evidence, 200)).append('\n');
    }

    private String relationConfidenceLabel(String confidence) {
        if (confidence == null) {
            return "未知";
        }
        return switch (confidence.trim().toUpperCase(Locale.ROOT)) {
            case "HIGH" -> "高置信度";
            case "MEDIUM" -> "中置信度";
            case "LOW" -> "低置信度";
            default -> confidence;
        };
    }

    private String relationConfirmLabel(String status) {
        if (status == null) {
            return "待确认";
        }
        return switch (status.trim().toUpperCase(Locale.ROOT)) {
            case "CONFIRMED" -> "已确认";
            case "REJECTED" -> "已驳回";
            default -> "待确认";
        };
    }

    private String trimAndCollapse(String value, int max) {
        if (value == null) {
            return "";
        }
        return truncate(value.trim().replaceAll("\\s+", " "), max);
    }

    /**
     * 读取项目内已审核通过的正式论文图谱：覆盖研究背景与问题、研究方法、实验与结果、不足与局限四大板块，
     * 并读取节点原文证据与页码；不会据此直接断言领域级科研空白。
     */
    private List<FormalGraphSummary> loadFormalGraphs(Long projectId, Map<Long, Paper> paperMap) {
        if (paperMap.isEmpty()) {
            return List.of();
        }
        List<PaperGraphFormal> formals = paperGraphFormalMapper.selectList(
                new LambdaQueryWrapper<PaperGraphFormal>()
                        .eq(PaperGraphFormal::getProjectId, projectId)
                        .eq(PaperGraphFormal::getStatus, FORMAL_STATUS_ACTIVE)
                        .eq(PaperGraphFormal::getDeleted, 0L)
                        .in(PaperGraphFormal::getPaperId, paperMap.keySet())
                        .orderByDesc(PaperGraphFormal::getRevision)
                        .orderByDesc(PaperGraphFormal::getId));
        Map<Long, PaperGraphFormal> latestByPaper = new LinkedHashMap<>();
        for (PaperGraphFormal formal : formals) {
            latestByPaper.putIfAbsent(formal.getPaperId(), formal);
        }
        List<FormalGraphSummary> result = new ArrayList<>();
        for (Map.Entry<Long, PaperGraphFormal> entry : latestByPaper.entrySet()) {
            PaperGraphFormal formal = entry.getValue();
            Paper paper = paperMap.get(formal.getPaperId());
            if (paper == null) {
                continue;
            }
            List<PaperGraphFormalNode> nodes = paperGraphFormalNodeMapper.selectList(
                    new LambdaQueryWrapper<PaperGraphFormalNode>()
                            .eq(PaperGraphFormalNode::getFormalId, formal.getId())
                            .eq(PaperGraphFormalNode::getProjectId, projectId)
                            .eq(PaperGraphFormalNode::getDeleted, 0L)
                            .in(PaperGraphFormalNode::getKnowledgeType, ALL_FORMAL_NODE_TYPES)
                            .orderByAsc(PaperGraphFormalNode::getSortOrder)
                            .orderByAsc(PaperGraphFormalNode::getId));
            if (nodes == null || nodes.isEmpty()) {
                continue;
            }
            Set<Long> nodeIds = new HashSet<>();
            for (PaperGraphFormalNode node : nodes) {
                if (node.getId() != null) {
                    nodeIds.add(node.getId());
                }
            }
            Map<Long, List<PaperGraphFormalEvidence>> evidenceByNode = new HashMap<>();
            if (!nodeIds.isEmpty()) {
                List<PaperGraphFormalEvidence> evidences = paperGraphFormalEvidenceMapper.selectList(
                        new LambdaQueryWrapper<PaperGraphFormalEvidence>()
                                .eq(PaperGraphFormalEvidence::getFormalId, formal.getId())
                                .eq(PaperGraphFormalEvidence::getProjectId, projectId)
                                .eq(PaperGraphFormalEvidence::getDeleted, 0L)
                                .in(PaperGraphFormalEvidence::getNodeId, nodeIds)
                                .orderByAsc(PaperGraphFormalEvidence::getPageNumber)
                                .orderByAsc(PaperGraphFormalEvidence::getId));
                if (evidences != null) {
                    for (PaperGraphFormalEvidence evidence : evidences) {
                        if (evidence.getNodeId() != null) {
                            evidenceByNode.computeIfAbsent(evidence.getNodeId(), key -> new ArrayList<>())
                                    .add(evidence);
                        }
                    }
                }
            }
            List<String> lines = new ArrayList<>();
            List<KnownEvidence> knownEvidences = new ArrayList<>();
            appendFormalSection(lines, knownEvidences, "研究背景与问题", nodes, evidenceByNode,
                    BACKGROUND_NODE_TYPES);
            appendFormalSection(lines, knownEvidences, "研究方法与技术路线", nodes, evidenceByNode,
                    METHOD_NODE_TYPES);
            appendFormalSection(lines, knownEvidences, "实验设计、数据集与结果", nodes, evidenceByNode,
                    EXPERIMENT_NODE_TYPES);
            appendFormalSection(lines, knownEvidences, "不足与局限、未来研究方向", nodes, evidenceByNode,
                    LIMITATION_NODE_TYPES);
            if (!lines.isEmpty()) {
                result.add(new FormalGraphSummary(paper.getId(), paper.getTitle(),
                        formal.getRevision(), List.copyOf(lines), List.copyOf(knownEvidences)));
            }
        }
        return result;
    }

    private void appendFormalSection(List<String> lines, List<KnownEvidence> knownEvidences,
                                     String sectionTitle, List<PaperGraphFormalNode> allNodes,
                                     Map<Long, List<PaperGraphFormalEvidence>> evidenceByNode,
                                     List<String> types) {
        List<PaperGraphFormalNode> sectionNodes = new ArrayList<>();
        for (PaperGraphFormalNode node : allNodes) {
            if (node.getKnowledgeType() != null
                    && types.contains(node.getKnowledgeType().trim().toUpperCase(Locale.ROOT))
                    && !PaperGraphSchema.TYPE_BOARD.equalsIgnoreCase(node.getKnowledgeType())
                    && !PaperGraphSchema.TYPE_PAPER.equalsIgnoreCase(node.getKnowledgeType())) {
                sectionNodes.add(node);
            }
        }
        if (sectionNodes.isEmpty()) {
            return;
        }
        lines.add("【" + sectionTitle + "】");
        int count = 0;
        for (PaperGraphFormalNode node : sectionNodes) {
            if (count >= FORMAL_GRAPH_NODES_PER_SECTION) {
                break;
            }
            count++;
            String nodeType = formalNodeTypeLabel(node.getKnowledgeType());
            String claim = CLAIM_AI_ANALYSIS.equalsIgnoreCase(node.getClaimNature())
                    ? "AI 分析" : "作者明确指出";
            String methodNature = formalMethodNatureLabel(node.getMethodNature());
            String detail = trimToNull(node.getSummary());
            if (detail == null) {
                detail = trimToNull(node.getContent());
            }
            if (detail != null) {
                detail = trimAndCollapse(detail, FORMAL_GRAPH_PREVIEW);
            }
            StringBuilder line = new StringBuilder("- [").append(nodeType).append("][").append(claim).append("] ")
                    .append(safe(node.getTitle()));
            if (!methodNature.isBlank()) {
                line.append("（方法性质：").append(methodNature).append("）");
            }
            if (detail != null) {
                line.append("：").append(detail);
            }
            lines.add(line.toString());
            int evCount = 0;
            for (PaperGraphFormalEvidence evidence : evidenceByNode.getOrDefault(node.getId(), List.of())) {
                if (evCount >= FORMAL_GRAPH_EVIDENCE_PER_NODE) {
                    break;
                }
                String evidenceText = trimToNull(evidence.getEvidenceText());
                if (evidenceText == null) {
                    evidenceText = trimToNull(evidence.getReasoning());
                }
                if (evidenceText == null) {
                    continue;
                }
                evCount++;
                String preview = trimAndCollapse(evidenceText, FORMAL_GRAPH_EVIDENCE_PREVIEW);
                String natureLabel = evidenceNatureLabel(evidence.getEvidenceNature());
                lines.add("    证据[" + (evidence.getPageNumber() == null ? "页码未知"
                        : "第" + evidence.getPageNumber() + "页")
                        + (natureLabel.isBlank() ? "" : " | " + natureLabel) + "]：" + preview);
                if (evidence.getPageNumber() != null) {
                    knownEvidences.add(new KnownEvidence(evidence.getPageNumber(),
                            truncate(evidenceText, 600)));
                }
            }
        }
    }

    private String formalNodeTypeLabel(String raw) {
        if (raw == null || raw.isBlank()) {
            return "知识节点";
        }
        return switch (raw.trim().toUpperCase(Locale.ROOT)) {
            case PaperGraphSchema.TYPE_BACKGROUND -> "领域背景";
            case PaperGraphSchema.TYPE_PROBLEM -> "现有问题";
            case PaperGraphSchema.TYPE_MOTIVATION -> "研究动机";
            case PaperGraphSchema.TYPE_THEORY -> "理论";
            case PaperGraphSchema.TYPE_CONCEPT -> "核心概念";
            case PaperGraphSchema.TYPE_THEORY_APPLICATION -> "理论应用";
            case PaperGraphSchema.TYPE_EXISTING_METHOD -> "已有方法";
            case PaperGraphSchema.TYPE_METHOD -> "研究方法";
            case PaperGraphSchema.TYPE_MODEL -> "模型";
            case PaperGraphSchema.TYPE_MODEL_MODULE -> "模型模块";
            case PaperGraphSchema.TYPE_ALGORITHM -> "算法";
            case PaperGraphSchema.TYPE_ALGORITHM_STEP -> "算法步骤";
            case PaperGraphSchema.TYPE_MECHANISM -> "关键机制";
            case PaperGraphSchema.TYPE_DATA_PROCESSING -> "数据处理";
            case PaperGraphSchema.TYPE_DATA_OPERATION -> "数据处理操作";
            case PaperGraphSchema.TYPE_IMPROVEMENT -> "创新与改进";
            case PaperGraphSchema.TYPE_EXPERIMENT -> "实验";
            case PaperGraphSchema.TYPE_DATASET -> "数据集";
            case PaperGraphSchema.TYPE_METRIC -> "评价指标";
            case PaperGraphSchema.TYPE_FINDING -> "实验发现";
            case PaperGraphSchema.TYPE_CONCLUSION -> "研究结论";
            case PaperGraphSchema.TYPE_LIMITATION -> "不足与局限";
            case PaperGraphSchema.TYPE_FUTURE_DIRECTION -> "未来研究方向";
            default -> raw;
        };
    }

    private String formalMethodNatureLabel(String raw) {
        if (raw == null || raw.isBlank()) {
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
        if (raw == null || raw.isBlank()) {
            return "";
        }
        return switch (raw.trim().toUpperCase(Locale.ROOT)) {
            case PaperGraphSchema.EVIDENCE_DIRECT -> "直接证据";
            case PaperGraphSchema.EVIDENCE_INFERRED -> "推理证据";
            default -> raw;
        };
    }

    private Map<Long, Paper> loadPapers(List<Long> paperIds) {
        Map<Long, Paper> result = new HashMap<>();
        if (paperIds.isEmpty()) {
            return result;
        }
        List<Paper> papers = paperMapper.selectBatchIds(paperIds);
        papers.forEach(paper -> {
            if (paper.getDeleted() == null || paper.getDeleted() == 0L) {
                result.put(paper.getId(), paper);
            }
        });
        return result;
    }

    private Map<Long, String> latestSummaries(Set<Long> paperIds) {
        Map<Long, String> result = new HashMap<>();
        if (paperIds.isEmpty()) {
            return result;
        }
        List<PaperSummary> summaries = paperSummaryMapper.selectList(new LambdaQueryWrapper<PaperSummary>()
                .in(PaperSummary::getPaperId, paperIds)
                .eq(PaperSummary::getDeleted, 0L)
                .eq(PaperSummary::getStatus, "COMPLETED")
                .orderByDesc(PaperSummary::getId));
        Set<Long> seen = new HashSet<>();
        for (PaperSummary summary : summaries) {
            if (seen.add(summary.getPaperId())) {
                result.put(summary.getPaperId(), summary.getContent());
            }
        }
        return result;
    }

    private List<Map<String, Object>> parseGaps(String raw) {
        if (raw == null) {
            return List.of();
        }
        int start = raw.indexOf('{');
        int end = raw.lastIndexOf('}');
        if (start < 0 || end <= start) {
            return List.of();
        }
        Map<?, ?> parsed = JsonUtils.fromJson(raw.substring(start, end + 1), Map.class);
        if (parsed == null || !(parsed.get("gaps") instanceof List<?> list)) {
            return List.of();
        }
        List<Map<String, Object>> result = new ArrayList<>();
        for (Object element : list) {
            if (element instanceof Map<?, ?> node) {
                @SuppressWarnings("unchecked")
                Map<String, Object> typed = (Map<String, Object>) node;
                result.add(typed);
            }
        }
        return result;
    }

    private List<GapEvidence> parseEvidence(Object node, Set<Long> allowedPaperIds,
                                            Map<Long, List<KnownEvidence>> knownEvidenceByPaper) {
        List<GapEvidence> evidence = new ArrayList<>();
        if (!(node instanceof List<?> list)) {
            return evidence;
        }
        for (Object element : list) {
            if (!(element instanceof Map<?, ?> map)) {
                continue;
            }
            Long paperId = toLong(map.get("paperId"));
            if (paperId == null || !allowedPaperIds.contains(paperId)) {
                continue;
            }
            String text = trimToNull(stringValue(map.get("evidenceText")));
            if (text == null) {
                continue;
            }
            text = truncate(text, 2000);
            Integer pageNumber = resolveAllowedPage(paperId, toInteger(map.get("pageNumber")), text,
                    knownEvidenceByPaper);
            evidence.add(new GapEvidence(paperId, pageNumber, text));
        }
        return evidence;
    }

    /**
     * 只有模型给出的页码能对应到项目正式图谱中该论文已有的带页码原文证据时才保留，
     * 否则置空，避免模型编造 PDF 页码。
     */
    private Integer resolveAllowedPage(Long paperId, Integer modelPage, String quote,
                                       Map<Long, List<KnownEvidence>> knownEvidenceByPaper) {
        List<KnownEvidence> knownList = knownEvidenceByPaper.getOrDefault(paperId, List.of());
        String target = normalizeForMatch(quote);
        if (knownList.isEmpty() || target.isEmpty()) {
            return null;
        }
        for (KnownEvidence known : knownList) {
            if (known.pageNumber() == null) {
                continue;
            }
            if (modelPage != null && !modelPage.equals(known.pageNumber())) {
                continue;
            }
            String source = normalizeForMatch(known.evidenceText());
            if (source.isEmpty()) {
                continue;
            }
            if (source.contains(target) || target.contains(source)) {
                return known.pageNumber();
            }
        }
        return null;
    }

    private String normalizeForMatch(String text) {
        if (text == null) {
            return "";
        }
        return text.replaceAll("[\\s\\p{Punct}\\u3000-\\u303F\\uFF00-\\uFFEF]+", "")
                .toLowerCase(Locale.ROOT);
    }

    private String normalizeOrigin(String origin) {
        if (origin == null || origin.isBlank()) {
            return ORIGIN_AI;
        }
        return ORIGIN_AUTHOR.equals(origin.trim().toUpperCase(Locale.ROOT)) ? ORIGIN_AUTHOR : ORIGIN_AI;
    }

    private ResearchGapResponse toResponse(ResearchGap gap) {
        GapEvidence[] evidence = JsonUtils.fromJson(gap.getEvidence(), GapEvidence[].class);
        return new ResearchGapResponse(gap.getId(), gap.getProjectId(), gap.getTitle(),
                gap.getDescription(), gap.getGapType(), gap.getOrigin(), gap.getRationale(),
                gap.getFeasibility(), gap.getPotentialValue(), gap.getConfidence(),
                gap.getEvidenceNote(), gap.getStatus(),
                evidence == null ? List.of() : List.of(evidence), gap.getModelName(),
                gap.getCorrectedFlag() != null && gap.getCorrectedFlag() == 1,
                gap.getCorrectedBy(), gap.getCorrectedAt(), gap.getCorrectionNote(),
                gap.getCreatedAt(), gap.getUpdatedAt());
    }

    /** 纠错历史只记录可被人工修改的语义字段 */
    private Map<String, Object> snapshot(ResearchGap gap) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("title", gap.getTitle());
        snapshot.put("description", gap.getDescription());
        snapshot.put("gapType", gap.getGapType());
        snapshot.put("origin", gap.getOrigin());
        snapshot.put("rationale", gap.getRationale());
        snapshot.put("feasibility", gap.getFeasibility());
        snapshot.put("potentialValue", gap.getPotentialValue());
        snapshot.put("confidence", gap.getConfidence());
        snapshot.put("evidenceNote", gap.getEvidenceNote());
        snapshot.put("status", gap.getStatus());
        return snapshot;
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private ResearchGap requireGap(Long gapId, Long userId, String roleCode) {
        ResearchGap gap = gapMapper.selectById(gapId);
        if (gap == null || (gap.getDeleted() != null && gap.getDeleted() != 0L)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "科研空白记录不存在或已删除");
        }
        accessGuard.require(gap.getProjectId(), userId, roleCode);
        return gap;
    }

    private String normalizeType(String type) {
        if (type == null || type.isBlank()) {
            return "RESEARCH_GAP";
        }
        String upper = type.trim().toUpperCase();
        if (!GAP_TYPES.contains(upper)) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "不支持的空白类型：" + type);
        }
        return upper;
    }

    private BigDecimal toConfidence(Object value) {
        if (value instanceof Number number) {
            double raw = Math.max(0d, Math.min(1d, number.doubleValue()));
            return BigDecimal.valueOf(raw).setScale(3, RoundingMode.HALF_UP);
        }
        return null;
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

    private Integer toInteger(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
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
}
