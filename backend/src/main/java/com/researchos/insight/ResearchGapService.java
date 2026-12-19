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
import com.researchos.papergraph.PaperGraphFormalNode;
import com.researchos.papergraph.PaperGraphSchema;
import com.researchos.papergraph.mapper.PaperGraphFormalMapper;
import com.researchos.papergraph.mapper.PaperGraphFormalNodeMapper;
import com.researchos.project.ProjectAccessGuard;
import com.researchos.quota.QuotaService;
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
    private static final int PAPER_LIMIT = 12;
    private static final int MAX_GAPS = 5;
    private static final int CONTENT_PREVIEW = 200;
    private static final int FORMAL_GRAPH_NODE_LIMIT = 24;
    private static final int FORMAL_GRAPH_PREVIEW = 240;
    private static final String FORMAL_STATUS_ACTIVE = "ACTIVE";
    private static final String CLAIM_AI_ANALYSIS = "AI_ANALYSIS";
    private static final BigDecimal SINGLE_PAPER_MAX_CONFIDENCE = new BigDecimal("0.500");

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

    public ResearchGapService(ResearchGapMapper gapMapper, KnowledgeItemMapper knowledgeItemMapper,
                              PaperMapper paperMapper, PaperSummaryMapper paperSummaryMapper,
                              ProjectPaperMapper projectPaperMapper, ProjectAccessGuard accessGuard,
                              ModelClient modelClient, ModelProperties modelProperties,
                              PromptTemplates promptTemplates, AuditService auditService,
                              QuotaService quotaService,
                              AiCorrectionHistoryService correctionHistoryService,
                              PaperGraphFormalMapper paperGraphFormalMapper,
                              PaperGraphFormalNodeMapper paperGraphFormalNodeMapper) {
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
    }

    private record FormalGraphSummary(Long paperId, String paperTitle, Integer revision,
                                      List<String> lines) {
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
        Map<Long, Paper> paperMap = loadPapers(paperIds);
        List<FormalGraphSummary> formalGraphs = loadFormalGraphs(projectId, paperMap);
        boolean singlePaperScope = paperMap.size() < 2;
        String userPrompt = buildPrompt(knowledge, paperMap, formalGraphs);

        String raw;
        try {
            raw = modelClient.complete(promptTemplates.researchGap(), userPrompt);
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
            gap.setStatus("PENDING");
            gap.setEvidence(JsonUtils.toJson(parseEvidence(node.get("evidence"), paperMap.keySet())));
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
                               List<FormalGraphSummary> formalGraphs) {
        StringBuilder builder = new StringBuilder("项目已审核知识：\n");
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
        builder.append("\n单篇论文正式图谱证据（仅用于当前论文范围内的局限、未验证场景与未来方向）：\n");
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
        return builder.toString();
    }

    /**
     * 读取项目内已审核通过的正式论文图谱，仅提取「不足与局限」与「未来研究方向」节点，
     * 供单篇论文场景分析当前论文的局限与后续方向；不会据此断言领域级科研空白。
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
        List<String> limitationTypes = List.of(
                PaperGraphSchema.TYPE_LIMITATION, PaperGraphSchema.TYPE_FUTURE_DIRECTION);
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
                            .in(PaperGraphFormalNode::getKnowledgeType, limitationTypes)
                            .orderByAsc(PaperGraphFormalNode::getSortOrder)
                            .orderByAsc(PaperGraphFormalNode::getId)
                            .last("LIMIT " + FORMAL_GRAPH_NODE_LIMIT));
            List<String> lines = new ArrayList<>();
            for (PaperGraphFormalNode node : nodes) {
                String kind = PaperGraphSchema.TYPE_FUTURE_DIRECTION.equalsIgnoreCase(node.getKnowledgeType())
                        ? "未来研究方向" : "不足与局限";
                String claim = CLAIM_AI_ANALYSIS.equalsIgnoreCase(node.getClaimNature())
                        ? "AI 分析" : "作者明确指出";
                String detail = trimToNull(node.getSummary());
                if (detail == null) {
                    detail = trimToNull(node.getContent());
                }
                if (detail != null) {
                    detail = truncate(detail.replaceAll("\\s+", " "), FORMAL_GRAPH_PREVIEW);
                }
                String line = "- [" + kind + "][" + claim + "] " + safe(node.getTitle());
                if (detail != null) {
                    line += "：" + detail;
                }
                lines.add(line);
            }
            if (!lines.isEmpty()) {
                result.add(new FormalGraphSummary(paper.getId(), paper.getTitle(),
                        formal.getRevision(), List.copyOf(lines)));
            }
        }
        return result;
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

    private List<GapEvidence> parseEvidence(Object node, Set<Long> allowedPaperIds) {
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
            // 输入只提供摘要级材料，没有页码信息；按提示词要求不得保留模型推测的页码
            Integer pageNumber = null;
            String text = truncate(stringValue(map.get("evidenceText")), 2000);
            evidence.add(new GapEvidence(paperId, pageNumber, text));
        }
        return evidence;
    }

    private ResearchGapResponse toResponse(ResearchGap gap) {
        GapEvidence[] evidence = JsonUtils.fromJson(gap.getEvidence(), GapEvidence[].class);
        return new ResearchGapResponse(gap.getId(), gap.getProjectId(), gap.getTitle(),
                gap.getDescription(), gap.getGapType(), gap.getRationale(), gap.getFeasibility(),
                gap.getPotentialValue(), gap.getConfidence(), gap.getStatus(),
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
        snapshot.put("rationale", gap.getRationale());
        snapshot.put("feasibility", gap.getFeasibility());
        snapshot.put("potentialValue", gap.getPotentialValue());
        snapshot.put("confidence", gap.getConfidence());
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
