package com.researchos.crosspaper;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.common.util.JsonUtils;
import com.researchos.crosspaper.dto.CrossPaperDtos.CompareAnalysisRequest;
import com.researchos.crosspaper.dto.CrossPaperDtos.CompareAnalysisResponse;
import com.researchos.crosspaper.dto.CrossPaperDtos.ComparePoint;
import com.researchos.crosspaper.dto.CrossPaperDtos.EntityInfo;
import com.researchos.crosspaper.dto.CrossPaperDtos.EvidenceRef;
import com.researchos.crosspaper.dto.CrossPaperDtos.JointReadingEvidence;
import com.researchos.crosspaper.dto.CrossPaperDtos.JointReadingPaper;
import com.researchos.crosspaper.dto.CrossPaperDtos.JointReadingResponse;
import com.researchos.crosspaper.dto.CrossPaperDtos.MatchTaskResponse;
import com.researchos.crosspaper.dto.CrossPaperDtos.PaperUsage;
import com.researchos.crosspaper.dto.CrossPaperDtos.RelatedPaperItem;
import com.researchos.crosspaper.dto.CrossPaperDtos.RelatedPapersResponse;
import com.researchos.crosspaper.mapper.CrossPaperEntityMapper;
import com.researchos.crosspaper.mapper.CrossPaperMappingMapper;
import com.researchos.crosspaper.mapper.CrossPaperTaskMapper;
import com.researchos.file.StoredFile;
import com.researchos.file.mapper.FileMapper;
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
 * 跨论文知识关联查询（弹框关联论文列表、联合阅读定位数据与 AI 对照分析）。
 * 只读取独立映射索引与原始正式图谱证据，不修改任何原始节点。
 */
@Service
public class CrossPaperQueryService {

    private static final Logger log = LoggerFactory.getLogger(CrossPaperQueryService.class);

    private static final int MAX_JOINT_PAPERS = 12;
    private static final int MAX_EVIDENCE_PER_PAPER = 60;
    private static final int MAX_PROMPT_EVIDENCE_PER_PAPER = 5;
    private static final int MAX_COMPARE_POINTS = 8;

    private final ProjectAccessGuard accessGuard;
    private final ProjectPaperMapper projectPaperMapper;
    private final PaperMapper paperMapper;
    private final FileMapper fileMapper;
    private final PaperGraphFormalMapper formalMapper;
    private final PaperGraphFormalNodeMapper formalNodeMapper;
    private final PaperGraphFormalEvidenceMapper formalEvidenceMapper;
    private final CrossPaperEntityMapper entityMapper;
    private final CrossPaperMappingMapper mappingMapper;
    private final CrossPaperTaskMapper crossTaskMapper;
    private final CrossPaperMatchService matchService;
    private final EffectiveModelResolver modelResolver;
    private final PromptTemplates promptTemplates;
    private final QuotaService quotaService;

    public CrossPaperQueryService(ProjectAccessGuard accessGuard,
                                  ProjectPaperMapper projectPaperMapper, PaperMapper paperMapper,
                                  FileMapper fileMapper,
                                  PaperGraphFormalMapper formalMapper,
                                  PaperGraphFormalNodeMapper formalNodeMapper,
                                  PaperGraphFormalEvidenceMapper formalEvidenceMapper,
                                  CrossPaperEntityMapper entityMapper,
                                  CrossPaperMappingMapper mappingMapper,
                                  CrossPaperTaskMapper crossTaskMapper,
                                  CrossPaperMatchService matchService,
                                  EffectiveModelResolver modelResolver,
                                  PromptTemplates promptTemplates,
                                  QuotaService quotaService) {
        this.accessGuard = accessGuard;
        this.projectPaperMapper = projectPaperMapper;
        this.paperMapper = paperMapper;
        this.fileMapper = fileMapper;
        this.formalMapper = formalMapper;
        this.formalNodeMapper = formalNodeMapper;
        this.formalEvidenceMapper = formalEvidenceMapper;
        this.entityMapper = entityMapper;
        this.mappingMapper = mappingMapper;
        this.crossTaskMapper = crossTaskMapper;
        this.matchService = matchService;
        this.modelResolver = modelResolver;
        this.promptTemplates = promptTemplates;
        this.quotaService = quotaService;
    }

    // ------------------------------------------------------------------ 弹框：关联论文列表

    public RelatedPapersResponse relatedPapers(Long projectId, Long paperId, Long nodeId,
                                               Long userId, String roleCode) {
        accessGuard.require(projectId, userId, roleCode);
        requirePaperInProject(projectId, paperId);
        PaperGraphFormal formal = findActiveFormal(projectId, paperId);
        if (formal == null) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "该论文尚无正式图谱，暂不支持跨论文查看");
        }
        PaperGraphFormalNode node = findFormalNode(formal.getId(), nodeId);
        if (node == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "知识节点不存在或已不在当前正式图谱中");
        }
        if (!CrossPaperTextNormalizer.isSupportedType(node.getKnowledgeType())) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                    "该知识类型暂不支持跨论文关联（仅支持研究方法与理论/核心概念）");
        }
        ResolvedNode resolved = resolveFreshMapping(projectId, formal, node);
        if (resolved == null) {
            Long taskId = ensureMatchTask(projectId, userId, roleCode, paperId);
            return new RelatedPapersResponse(projectId, paperId, nodeId, node.getTitle(),
                    node.getKnowledgeType(), "MATCHING", true, taskId, null,
                    null, null, null, null, List.of());
        }
        CrossPaperEntity entity = resolved.entity();
        CrossPaperMapping mapping = resolved.mapping();
        EntityInfo entityInfo = toEntityInfo(entity);
        Set<Long> relatedEntityIds = relatedEntityIds(projectId, entity);

        List<CrossPaperMapping> relatedMappings = mappingMapper.selectList(new LambdaQueryWrapper<CrossPaperMapping>()
                .eq(CrossPaperMapping::getProjectId, projectId)
                .in(CrossPaperMapping::getEntityId, relatedEntityIds)
                .eq(CrossPaperMapping::getDeleted, 0L)
                .orderByAsc(CrossPaperMapping::getId));
        Set<Long> linkedPaperIds = linkedPaperIds(projectId);
        Map<Long, Paper> paperCache = new LinkedHashMap<>();
        Map<Long, RelatedAggregate> aggregates = new LinkedHashMap<>();
        for (CrossPaperMapping item : relatedMappings) {
            if (paperId.equals(item.getPaperId()) || !linkedPaperIds.contains(item.getPaperId())) {
                continue;
            }
            PaperGraphFormalNode relatedNode = findFormalNode(item.getFormalId(), item.getNodeId());
            if (relatedNode == null) {
                continue;
            }
            CrossPaperEntity targetEntity = entityMapper.selectById(item.getEntityId());
            if (targetEntity == null || isDeleted(targetEntity.getDeleted())) {
                continue;
            }
            int evidenceCount = (int) countEvidence(item.getFormalId(), item.getNodeId());
            int score = relevanceScore(item.getMatchType(), evidenceCount);
            RelatedAggregate aggregate = aggregates.computeIfAbsent(item.getPaperId(), id -> new RelatedAggregate());
            if (aggregate.best == null || compareMatch(item, aggregate.best) > 0) {
                aggregate.best = item;
                aggregate.bestScore = score;
                aggregate.evidenceCount = evidenceCount;
                aggregate.nodeTitle = relatedNode.getTitle();
                aggregate.nodeId = relatedNode.getId();
            } else {
                aggregate.evidenceCount = Math.max(aggregate.evidenceCount, evidenceCount);
            }
        }
        List<RelatedPaperItem> relatedPapers = new ArrayList<>();
        for (Map.Entry<Long, RelatedAggregate> entry : aggregates.entrySet()) {
            Paper paper = paperCache.computeIfAbsent(entry.getKey(), id -> paperMapper.selectById(id));
            CrossPaperMapping best = entry.getValue().best;
            if (best == null) {
                continue;
            }
            int score = relevanceScore(best.getMatchType(), entry.getValue().evidenceCount);
            relatedPapers.add(new RelatedPaperItem(entry.getKey(),
                    paper == null ? "未知论文" : paper.getTitle(),
                    score, relevanceLabel(best.getMatchType()),
                    best.getMatchType(), matchTypeLabel(best.getMatchType()),
                    best.getConfidence() == null ? 0d : best.getConfidence().doubleValue(),
                    best.getMatchReason(), entry.getValue().evidenceCount,
                    entry.getValue().nodeTitle, entry.getValue().nodeId));
        }
        relatedPapers.sort(Comparator.comparingInt(RelatedPaperItem::relevanceScore).reversed()
                .thenComparing(RelatedPaperItem::paperId));
        return new RelatedPapersResponse(projectId, paperId, nodeId, node.getTitle(),
                node.getKnowledgeType(), "MATCHED", false, null, entityInfo,
                mapping.getMatchType(), matchTypeLabel(mapping.getMatchType()),
                mapping.getConfidence() == null ? null : mapping.getConfidence().doubleValue(),
                mapping.getMatchReason(), relatedPapers);
    }

    // ------------------------------------------------------------------ 联合阅读数据

    public JointReadingResponse jointReading(Long projectId, Long paperId, Long nodeId,
                                             List<Long> paperIds, Long userId, String roleCode) {
        accessGuard.require(projectId, userId, roleCode);
        requirePaperInProject(projectId, paperId);
        LinkedHashSet<Long> selected = new LinkedHashSet<>();
        if (paperIds != null) {
            for (Long id : paperIds) {
                if (id != null && id > 0) {
                    selected.add(id);
                }
            }
        }
        if (selected.isEmpty()) {
            selected.add(paperId);
        }
        if (selected.size() > MAX_JOINT_PAPERS) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                    "联合阅读一次最多选择 " + MAX_JOINT_PAPERS + " 篇论文");
        }
        for (Long id : selected) {
            requirePaperInProject(projectId, id);
        }
        PaperGraphFormal formal = findActiveFormal(projectId, paperId);
        if (formal == null) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "该论文尚无正式图谱，暂不支持联合阅读");
        }
        PaperGraphFormalNode node = findFormalNode(formal.getId(), nodeId);
        if (node == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "知识节点不存在或已不在当前正式图谱中");
        }
        ResolvedNode resolved = resolveFreshMapping(projectId, formal, node);
        if (resolved == null) {
            ensureMatchTask(projectId, userId, roleCode, paperId);
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "该节点的跨论文关联尚未完成，请稍后重试");
        }
        JointBundle bundle = buildJointBundle(projectId, resolved.entity(), new ArrayList<>(selected));
        return new JointReadingResponse(projectId, resolved.entity().getId(),
                resolved.entity().getCanonicalName(), resolved.entity().getKnowledgeType(),
                resolved.entity().getEntityLevel(), resolved.entity().getDefinition(),
                bundle.familyName(), node.getId(), node.getTitle(), paperId, bundle.papers());
    }

    private JointBundle buildJointBundle(Long projectId, CrossPaperEntity entity, List<Long> paperIds) {
        Set<Long> relatedEntityIds = relatedEntityIds(projectId, entity);
        String familyName = familyNameOf(entity);
        List<JointReadingPaper> result = new ArrayList<>();
        for (Long id : paperIds) {
            Paper paper = paperMapper.selectById(id);
            if (paper == null || isDeleted(paper.getDeleted())) {
                continue;
            }
            StoredFile file = paper.getFileId() == null ? null : fileMapper.selectById(paper.getFileId());
            PaperGraphFormal formal = findActiveFormal(projectId, id);
            List<JointReadingEvidence> evidenceItems = new ArrayList<>();
            String bestMatchType = null;
            double bestConfidence = 0d;
            if (formal != null) {
                List<CrossPaperMapping> mappings = mappingMapper.selectList(
                        new LambdaQueryWrapper<CrossPaperMapping>()
                                .eq(CrossPaperMapping::getProjectId, projectId)
                                .eq(CrossPaperMapping::getPaperId, id)
                                .in(CrossPaperMapping::getEntityId, relatedEntityIds)
                                .eq(CrossPaperMapping::getDeleted, 0L)
                                .orderByAsc(CrossPaperMapping::getId));
                List<CrossPaperMapping> validMappings = new ArrayList<>();
                Set<Long> nodeIds = new LinkedHashSet<>();
                for (CrossPaperMapping item : mappings) {
                    PaperGraphFormalNode mappedNode = findFormalNode(formal.getId(), item.getNodeId());
                    if (mappedNode == null || !relatedEntityIds.contains(item.getEntityId())) {
                        continue;
                    }
                    validMappings.add(item);
                    nodeIds.add(mappedNode.getId());
                }
                for (CrossPaperMapping item : validMappings) {
                    if (bestMatchType == null || matchPriority(item.getMatchType()) > matchPriority(bestMatchType)) {
                        bestMatchType = item.getMatchType();
                        bestConfidence = item.getConfidence() == null ? 0d : item.getConfidence().doubleValue();
                    }
                }
                if (!nodeIds.isEmpty()) {
                    List<PaperGraphFormalEvidence> evidences = formalEvidenceMapper.selectList(
                            new LambdaQueryWrapper<PaperGraphFormalEvidence>()
                                    .eq(PaperGraphFormalEvidence::getFormalId, formal.getId())
                                    .in(PaperGraphFormalEvidence::getNodeId, nodeIds)
                                    .eq(PaperGraphFormalEvidence::getDeleted, 0L)
                                    .orderByAsc(PaperGraphFormalEvidence::getPageNumber)
                                    .orderByAsc(PaperGraphFormalEvidence::getId));
                    Map<Long, CrossPaperMapping> mappingByNode = new LinkedHashMap<>();
                    for (CrossPaperMapping item : validMappings) {
                        mappingByNode.putIfAbsent(item.getNodeId(), item);
                    }
                    Set<String> seen = new LinkedHashSet<>();
                    for (PaperGraphFormalEvidence evidence : evidences) {
                        if (evidenceItems.size() >= MAX_EVIDENCE_PER_PAPER) {
                            break;
                        }
                        String dedupKey = evidence.getPageNumber() + "|" + safe(evidence.getEvidenceText());
                        if (!seen.add(dedupKey)) {
                            continue;
                        }
                        CrossPaperMapping mapping = mappingByNode.get(evidence.getNodeId());
                        PaperGraphFormalNode evidenceNode = findFormalNode(formal.getId(), evidence.getNodeId());
                        String matchType = mapping == null ? bestMatchType : mapping.getMatchType();
                        evidenceItems.add(new JointReadingEvidence(evidence.getId(), evidence.getNodeId(),
                                evidenceNode == null ? null : evidenceNode.getTitle(),
                                evidenceNode == null ? null : evidenceNode.getKnowledgeType(),
                                matchType, matchTypeLabel(matchType), evidence.getEvidenceNature(),
                                evidence.getSourceKind(), evidence.getChunkId(), evidence.getPageNumber(),
                                evidence.getSection(), evidence.getEvidenceText(), evidence.getReasoning(),
                                isTrue(evidence.getNeedsConfirmation())));
                    }
                }
            }
            evidenceItems.sort(Comparator.comparing((JointReadingEvidence item) ->
                            item.pageNumber() == null ? Integer.MAX_VALUE : item.pageNumber())
                    .thenComparing(item -> item.evidenceId() == null ? Long.MAX_VALUE : item.evidenceId()));
            int score = bestMatchType == null ? 0 : relevanceScore(bestMatchType, evidenceItems.size());
            result.add(new JointReadingPaper(id, paper.getTitle(), paper.getFileId(),
                    file == null ? null : file.getFileType(), paper.getPageCount(),
                    bestMatchType, matchTypeLabel(bestMatchType), score, evidenceItems));
        }
        return new JointBundle(familyName, result);
    }

    // ------------------------------------------------------------------ AI 对照分析

    public CompareAnalysisResponse compareAnalysis(Long projectId, Long userId, String roleCode,
                                                   CompareAnalysisRequest request) {
        accessGuard.require(projectId, userId, roleCode);
        if (request == null || request.paperId() == null || request.nodeId() == null) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "缺少论文或知识节点标识");
        }
        Long paperId = request.paperId();
        Long nodeId = request.nodeId();
        requirePaperInProject(projectId, paperId);
        LinkedHashSet<Long> selected = new LinkedHashSet<>();
        if (request.paperIds() != null) {
            for (Long id : request.paperIds()) {
                if (id != null && id > 0) {
                    selected.add(id);
                }
            }
        }
        if (selected.size() < 2) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "对照分析至少需要选择两篇论文");
        }
        if (selected.size() > MAX_JOINT_PAPERS) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                    "对照分析一次最多选择 " + MAX_JOINT_PAPERS + " 篇论文");
        }
        for (Long id : selected) {
            requirePaperInProject(projectId, id);
        }
        PaperGraphFormal formal = findActiveFormal(projectId, paperId);
        if (formal == null) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "该论文尚无正式图谱，暂不支持对照分析");
        }
        PaperGraphFormalNode node = findFormalNode(formal.getId(), nodeId);
        if (node == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "知识节点不存在或已不在当前正式图谱中");
        }
        ResolvedNode resolved = resolveFreshMapping(projectId, formal, node);
        if (resolved == null) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "该节点的跨论文关联尚未完成，请稍后重试");
        }
        CrossPaperEntity entity = resolved.entity();
        JointBundle bundle = buildJointBundle(projectId, entity, new ArrayList<>(selected));
        String userPrompt = buildComparePrompt(entity, bundle.papers());
        EffectiveModelResolver.ResolvedModel model = modelResolver.resolveSnapshot(userId, null);
        ModelCallContext.open(userId, null, null, "CROSS_PAPER_COMPARE");
        try {
            Map<String, Object> response = null;
            RuntimeException lastError = null;
            for (int attempt = 1; attempt <= 2; attempt++) {
                try {
                    String raw = model.client().complete(promptTemplates.crossPaperCompare(), userPrompt);
                    response = parseJsonObject(raw);
                    if (response != null) {
                        break;
                    }
                    log.warn("跨论文对照分析第 {} 次输出无法解析 entityId={}", attempt, entity.getId());
                } catch (RuntimeException ex) {
                    if (ex instanceof BusinessException business) {
                        throw business;
                    }
                    lastError = ex;
                    log.warn("跨论文对照分析第 {} 次模型调用失败 entityId={}: {}",
                            attempt, entity.getId(), ex.getMessage());
                }
            }
            if (response == null) {
                throw new BusinessException(ResultCode.MODEL_CALL_FAILED,
                        "对照分析生成失败，请稍后重试"
                                + (lastError == null ? "" : "：" + lastError.getMessage()));
            }
            CompareAnalysisResponse result = validateCompareResponse(response, bundle.papers(), entity);
            try {
                quotaService.consume(userId, "CROSS_PAPER_COMPARE", 1, "AI 多论文联合阅读对照分析");
            } catch (BusinessException ex) {
                if (ex.getResultCode() == ResultCode.QUOTA_EXCEEDED) {
                    throw ex;
                }
                log.warn("跨论文对照分析额度扣减失败 entityId={}: {}", entity.getId(), ex.getMessage());
            }
            return result;
        } finally {
            ModelCallContext.clear();
        }
    }

    private String buildComparePrompt(CrossPaperEntity entity, List<JointReadingPaper> papers) {
        StringBuilder builder = new StringBuilder();
        builder.append("当前知识节点：\n");
        builder.append("- 规范名称：").append(safe(entity.getCanonicalName())).append('\n');
        builder.append("- 知识类型：").append(safe(entity.getKnowledgeType()))
                .append("（类别：").append(entity.getKnowledgeCategory()).append("）\n");
        if (entity.getDefinition() != null && !entity.getDefinition().isBlank()) {
            builder.append("- 简要定义：")
                    .append(CrossPaperTextNormalizer.truncate(entity.getDefinition(), 300)).append('\n');
        }
        builder.append("\n选中论文与已定位原文证据：\n");
        for (JointReadingPaper paper : papers) {
            builder.append("\n论文 paperId=").append(paper.paperId())
                    .append("《").append(safe(paper.title())).append("》\n");
            int count = 0;
            for (JointReadingEvidence evidence : paper.evidences()) {
                if (count >= MAX_PROMPT_EVIDENCE_PER_PAPER) {
                    break;
                }
                if (evidence.evidenceText() == null || evidence.evidenceText().isBlank()) {
                    continue;
                }
                builder.append("  - paperId=").append(paper.paperId())
                        .append(" | 页码=").append(evidence.pageNumber() == null ? "未知" : evidence.pageNumber())
                        .append(" | 来源节点=").append(safe(evidence.nodeTitle()))
                        .append(" | 原文=").append(CrossPaperTextNormalizer.truncate(evidence.evidenceText(), 320))
                        .append('\n');
                count++;
            }
            if (count == 0) {
                builder.append("  （该论文暂无可用原文证据）\n");
            }
        }
        builder.append("\n请严格基于以上原文证据归纳各论文使用方式、共同点与差异，并输出约定 JSON。");
        return builder.toString();
    }

    private CompareAnalysisResponse validateCompareResponse(Map<String, Object> response,
                                                            List<JointReadingPaper> papers,
                                                            CrossPaperEntity entity) {
        Map<Long, JointReadingPaper> paperById = new LinkedHashMap<>();
        for (JointReadingPaper paper : papers) {
            paperById.put(paper.paperId(), paper);
        }
        List<PaperUsage> usages = new ArrayList<>();
        if (response.get("papers") instanceof List<?> rawUsages) {
            Set<Long> seen = new LinkedHashSet<>();
            for (Object item : rawUsages) {
                if (item instanceof Map<?, ?> map) {
                    Long paperId = longValue(map.get("paperId"));
                    String usage = stringValue(map.get("usage"));
                    if (paperId != null && paperById.containsKey(paperId) && usage != null
                            && !usage.isBlank() && seen.add(paperId)) {
                        usages.add(new PaperUsage(paperId, paperById.get(paperId).title(), usage.trim()));
                    }
                }
            }
        }
        List<ComparePoint> commonalities = validatePoints(response.get("commonalities"), paperById);
        List<ComparePoint> differences = validatePoints(response.get("differences"), paperById);
        String note = stringValue(response.get("note"));
        if ((commonalities.isEmpty() && differences.isEmpty()) && (note == null || note.isBlank())) {
            note = "模型未返回可核验到原文证据的对照结论，请结合原文人工判断。";
        }
        return new CompareAnalysisResponse(entity.getId(), entity.getCanonicalName(), usages,
                commonalities, differences, note);
    }

    private List<ComparePoint> validatePoints(Object rawPoints, Map<Long, JointReadingPaper> paperById) {
        List<ComparePoint> points = new ArrayList<>();
        if (!(rawPoints instanceof List<?> list)) {
            return points;
        }
        for (Object item : list) {
            if (points.size() >= MAX_COMPARE_POINTS) {
                break;
            }
            if (!(item instanceof Map<?, ?> map)) {
                continue;
            }
            String text = stringValue(map.get("text"));
            if (text == null || text.isBlank()) {
                continue;
            }
            List<Long> paperIds = new ArrayList<>();
            if (map.get("paperIds") instanceof List<?> rawIds) {
                for (Object rawId : rawIds) {
                    Long id = longValue(rawId);
                    if (id != null && paperById.containsKey(id) && !paperIds.contains(id)) {
                        paperIds.add(id);
                    }
                }
            }
            List<EvidenceRef> refs = new ArrayList<>();
            if (map.get("evidenceRefs") instanceof List<?> rawRefs) {
                for (Object rawRef : rawRefs) {
                    if (!(rawRef instanceof Map<?, ?> refMap)) {
                        continue;
                    }
                    Long paperId = longValue(refMap.get("paperId"));
                    Integer pageNumber = intValue(refMap.get("pageNumber"));
                    String quote = stringValue(refMap.get("quote"));
                    if (paperId == null || !paperById.containsKey(paperId) || quote == null || quote.isBlank()) {
                        continue;
                    }
                    JointReadingPaper paper = paperById.get(paperId);
                    if (!quoteGrounded(paper, pageNumber, quote)) {
                        continue;
                    }
                    refs.add(new EvidenceRef(paperId, pageNumber, CrossPaperTextNormalizer.truncate(quote.trim(), 300)));
                    if (!paperIds.contains(paperId)) {
                        paperIds.add(paperId);
                    }
                }
            }
            if (refs.isEmpty()) {
                continue;
            }
            String pointText = CrossPaperTextNormalizer.truncate(text.trim(), 600);
            points.add(new ComparePoint(pointText, paperIds, refs));
        }
        return points;
    }

    private boolean quoteGrounded(JointReadingPaper paper, Integer pageNumber, String quote) {
        String normalizedQuote = normalizeForCompare(quote);
        if (normalizedQuote.length() < 4) {
            return false;
        }
        for (JointReadingEvidence evidence : paper.evidences()) {
            if (pageNumber != null && evidence.pageNumber() != null
                    && !pageNumber.equals(evidence.pageNumber())) {
                continue;
            }
            String normalizedText = normalizeForCompare(evidence.evidenceText());
            if (normalizedText.contains(normalizedQuote) || normalizedQuote.contains(normalizedText)) {
                return true;
            }
        }
        return false;
    }

    private String normalizeForCompare(String text) {
        if (text == null) {
            return "";
        }
        return text.toLowerCase(Locale.ROOT).replaceAll("[\\s\\p{Punct}，。；：、“”‘’（）《》【】]+", "");
    }

    // ------------------------------------------------------------------ 映射与实体解析

    private ResolvedNode resolveFreshMapping(Long projectId, PaperGraphFormal formal, PaperGraphFormalNode node) {
        List<CrossPaperMapping> mappings = mappingMapper.selectList(new LambdaQueryWrapper<CrossPaperMapping>()
                .eq(CrossPaperMapping::getProjectId, projectId)
                .eq(CrossPaperMapping::getPaperId, formal.getPaperId())
                .eq(CrossPaperMapping::getNodeId, node.getId())
                .eq(CrossPaperMapping::getDeleted, 0L)
                .orderByDesc(CrossPaperMapping::getId)
                .last("LIMIT 1"));
        if (mappings.isEmpty()) {
            return null;
        }
        CrossPaperMapping mapping = mappings.get(0);
        boolean fresh = mapping.getFormalId() != null && mapping.getFormalId().equals(formal.getId())
                && safe(mapping.getNodeTitle()).equals(safe(node.getTitle()))
                && safe(mapping.getNodeType()).equals(safe(node.getKnowledgeType()));
        CrossPaperEntity entity = entityMapper.selectById(mapping.getEntityId());
        if (!fresh || entity == null || isDeleted(entity.getDeleted())
                || !projectId.equals(entity.getProjectId())) {
            mappingMapper.update(null, new LambdaUpdateWrapper<CrossPaperMapping>()
                    .eq(CrossPaperMapping::getId, mapping.getId())
                    .setSql("deleted = id"));
            return null;
        }
        return new ResolvedNode(entity, mapping);
    }

    private Long ensureMatchTask(Long projectId, Long userId, String roleCode, Long paperId) {
        List<CrossPaperTask> active = crossTaskMapper.selectList(new LambdaQueryWrapper<CrossPaperTask>()
                .eq(CrossPaperTask::getProjectId, projectId)
                .eq(CrossPaperTask::getPaperId, paperId)
                .eq(CrossPaperTask::getDeleted, 0L)
                .in(CrossPaperTask::getStatus, List.of(CrossPaperMatchService.STATUS_PENDING,
                        CrossPaperMatchService.STATUS_RUNNING))
                .last("LIMIT 1"));
        if (!active.isEmpty()) {
            return active.get(0).getTaskId();
        }
        MatchTaskResponse response = matchService.requestMatch(projectId, userId, roleCode, paperId);
        return response.taskId();
    }

    private Set<Long> relatedEntityIds(Long projectId, CrossPaperEntity entity) {
        Set<Long> ids = new LinkedHashSet<>();
        ids.add(entity.getId());
        if (CrossPaperMatchService.LEVEL_FAMILY.equals(entity.getEntityLevel())) {
            ids.addAll(childEntityIds(projectId, entity.getId()));
        }
        if (entity.getParentEntityId() != null) {
            ids.add(entity.getParentEntityId());
            ids.addAll(childEntityIds(projectId, entity.getParentEntityId()));
        }
        return ids;
    }

    private List<Long> childEntityIds(Long projectId, Long parentEntityId) {
        List<CrossPaperEntity> children = entityMapper.selectList(new LambdaQueryWrapper<CrossPaperEntity>()
                .eq(CrossPaperEntity::getProjectId, projectId)
                .eq(CrossPaperEntity::getParentEntityId, parentEntityId)
                .eq(CrossPaperEntity::getDeleted, 0L));
        List<Long> ids = new ArrayList<>();
        for (CrossPaperEntity child : children) {
            ids.add(child.getId());
        }
        return ids;
    }

    private EntityInfo toEntityInfo(CrossPaperEntity entity) {
        String familyName = familyNameOf(entity);
        return new EntityInfo(entity.getId(), entity.getCanonicalName(), entity.getKnowledgeType(),
                entity.getKnowledgeCategory(), entity.getEntityLevel(), entity.getDefinition(),
                familyName, CrossPaperMatchService.LEVEL_FAMILY.equals(entity.getEntityLevel())
                ? entity.getId() : entity.getParentEntityId());
    }

    private String familyNameOf(CrossPaperEntity entity) {
        if (CrossPaperMatchService.LEVEL_FAMILY.equals(entity.getEntityLevel())) {
            return entity.getCanonicalName();
        }
        if (entity.getParentEntityId() != null) {
            CrossPaperEntity parent = entityMapper.selectById(entity.getParentEntityId());
            if (parent != null && !isDeleted(parent.getDeleted())) {
                return parent.getCanonicalName();
            }
        }
        return null;
    }

    private Set<Long> linkedPaperIds(Long projectId) {
        List<ProjectPaper> rows = projectPaperMapper.selectList(new LambdaQueryWrapper<ProjectPaper>()
                .eq(ProjectPaper::getProjectId, projectId)
                .eq(ProjectPaper::getDeleted, 0L));
        Set<Long> ids = new LinkedHashSet<>();
        for (ProjectPaper row : rows) {
            ids.add(row.getPaperId());
        }
        return ids;
    }

    private PaperGraphFormal findActiveFormal(Long projectId, Long paperId) {
        List<PaperGraphFormal> list = formalMapper.selectList(new LambdaQueryWrapper<PaperGraphFormal>()
                .eq(PaperGraphFormal::getProjectId, projectId)
                .eq(PaperGraphFormal::getPaperId, paperId)
                .eq(PaperGraphFormal::getStatus, "ACTIVE")
                .eq(PaperGraphFormal::getDeleted, 0L)
                .orderByDesc(PaperGraphFormal::getId)
                .last("LIMIT 1"));
        return list.isEmpty() ? null : list.get(0);
    }

    private PaperGraphFormalNode findFormalNode(Long formalId, Long nodeId) {
        if (formalId == null || nodeId == null) {
            return null;
        }
        PaperGraphFormalNode node = formalNodeMapper.selectById(nodeId);
        if (node == null || isDeleted(node.getDeleted()) || !formalId.equals(node.getFormalId())) {
            return null;
        }
        return node;
    }

    private long countEvidence(Long formalId, Long nodeId) {
        Long count = formalEvidenceMapper.selectCount(new LambdaQueryWrapper<PaperGraphFormalEvidence>()
                .eq(PaperGraphFormalEvidence::getFormalId, formalId)
                .eq(PaperGraphFormalEvidence::getNodeId, nodeId)
                .eq(PaperGraphFormalEvidence::getDeleted, 0L));
        return count == null ? 0 : count;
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

    // ------------------------------------------------------------------ 相关度与匹配标签

    /**
     * 展示相关度：仅由匹配关系与原文证据密度按固定规则计算（非模型随机概率），
     * 与「实体匹配可信度 confidence」严格区分。
     */
    private int relevanceScore(String matchType, int evidenceCount) {
        int base = switch (matchType == null ? "" : matchType) {
            case CrossPaperMatchService.MATCH_SAME_ENTITY -> 85;
            case CrossPaperMatchService.MATCH_VERSION_VARIANT -> 72;
            case CrossPaperMatchService.MATCH_FAMILY_MEMBER -> 65;
            default -> 50;
        };
        if (evidenceCount > 0) {
            base += 8;
        }
        if (evidenceCount >= 2) {
            base += 4;
        }
        return Math.min(base, 98);
    }

    private String relevanceLabel(String matchType) {
        return switch (matchType == null ? "" : matchType) {
            case CrossPaperMatchService.MATCH_SAME_ENTITY -> "同一知识实体";
            case CrossPaperMatchService.MATCH_VERSION_VARIANT -> "同体系版本变体";
            case CrossPaperMatchService.MATCH_FAMILY_MEMBER -> "同一知识体系";
            default -> "相关";
        };
    }

    private String matchTypeLabel(String matchType) {
        return switch (matchType == null ? "" : matchType) {
            case CrossPaperMatchService.MATCH_SAME_ENTITY -> "同一实体";
            case CrossPaperMatchService.MATCH_VERSION_VARIANT -> "版本变体";
            case CrossPaperMatchService.MATCH_FAMILY_MEMBER -> "体系成员";
            default -> "";
        };
    }

    private int matchPriority(String matchType) {
        return switch (matchType == null ? "" : matchType) {
            case CrossPaperMatchService.MATCH_SAME_ENTITY -> 3;
            case CrossPaperMatchService.MATCH_VERSION_VARIANT -> 2;
            case CrossPaperMatchService.MATCH_FAMILY_MEMBER -> 1;
            default -> 0;
        };
    }

    private int compareMatch(CrossPaperMapping left, CrossPaperMapping right) {
        int priority = Integer.compare(matchPriority(left.getMatchType()), matchPriority(right.getMatchType()));
        if (priority != 0) {
            return priority;
        }
        double leftConfidence = left.getConfidence() == null ? 0d : left.getConfidence().doubleValue();
        double rightConfidence = right.getConfidence() == null ? 0d : right.getConfidence().doubleValue();
        return Double.compare(leftConfidence, rightConfidence);
    }

    // ------------------------------------------------------------------ JSON 工具

    private Map<String, Object> parseJsonObject(String raw) {
        if (raw == null) {
            return null;
        }
        int start = raw.indexOf('{');
        int end = raw.lastIndexOf('}');
        if (start < 0 || end <= start) {
            return null;
        }
        try {
            Object parsed = JsonUtils.fromJson(raw.substring(start, end + 1), Map.class);
            if (parsed instanceof Map<?, ?> map) {
                Map<String, Object> result = new LinkedHashMap<>();
                for (Map.Entry<?, ?> entry : map.entrySet()) {
                    if (entry.getKey() != null) {
                        result.put(String.valueOf(entry.getKey()), entry.getValue());
                    }
                }
                return result;
            }
        } catch (RuntimeException ignored) {
            return null;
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

    private Integer intValue(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value instanceof String text) {
            try {
                return Integer.parseInt(text.trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private String stringValue(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private boolean isDeleted(Long deleted) {
        return deleted != null && deleted != 0L;
    }

    private boolean isTrue(Integer value) {
        return value != null && value != 0;
    }

    private String safe(String value) {
        return value == null ? "" : value;
    }

    private record ResolvedNode(CrossPaperEntity entity, CrossPaperMapping mapping) {
    }

    private record JointBundle(String familyName, List<JointReadingPaper> papers) {
    }

    private static final class RelatedAggregate {
        private CrossPaperMapping best;
        private int bestScore;
        private int evidenceCount;
        private String nodeTitle;
        private Long nodeId;
    }
}
