package com.researchos.crosspaper;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.common.util.JsonUtils;
import com.researchos.crosspaper.mapper.CrossPaperEntityMapper;
import com.researchos.crosspaper.mapper.CrossPaperMappingMapper;
import com.researchos.literature.Paper;
import com.researchos.literature.PaperService;
import com.researchos.model.EffectiveModelResolver;
import com.researchos.model.PromptTemplates;
import com.researchos.observability.ModelCallContext;
import com.researchos.papergraph.PaperGraphFormal;
import com.researchos.papergraph.PaperGraphFormalEvidence;
import com.researchos.papergraph.PaperGraphFormalNode;
import com.researchos.papergraph.PaperGraphSchema;
import com.researchos.papergraph.mapper.PaperGraphFormalEvidenceMapper;
import com.researchos.papergraph.mapper.PaperGraphFormalMapper;
import com.researchos.papergraph.mapper.PaperGraphFormalNodeMapper;
import com.researchos.report.AnalysisReport;
import com.researchos.report.AnalysisReportService;
import com.researchos.report.dto.ReportResponse;
import com.researchos.researchrelation.ResearchRelationService;
import com.researchos.researchrelation.dto.ReportResearchRelation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 多文献比较报告：只基于用户勾选论文的正式知识图谱与跨论文知识关联索引生成，
 * 不再读取 PDF 分块重新分析全文。重点对比共同研究方法（模型/算法/技术）、
 * 数据处理、实验技术的差异与改进，以及各论文优缺点与作者/AI 局限。
 */
@Service
public class CrossPaperReportService {

    private static final Logger log = LoggerFactory.getLogger(CrossPaperReportService.class);

    private static final int MAX_PAPERS = 4;
    private static final int MAX_MODEL_ATTEMPTS = 2;

    private static final Set<String> METHOD_COMPARE_TYPES = Set.of(
            PaperGraphSchema.TYPE_MODEL, PaperGraphSchema.TYPE_ALGORITHM,
            PaperGraphSchema.TYPE_METHOD, PaperGraphSchema.TYPE_EXISTING_METHOD,
            PaperGraphSchema.TYPE_IMPROVEMENT, PaperGraphSchema.TYPE_MECHANISM);
    private static final Set<String> DATA_NODE_TYPES = Set.of(
            PaperGraphSchema.TYPE_DATA_PROCESSING, PaperGraphSchema.TYPE_DATA_OPERATION,
            PaperGraphSchema.TYPE_DATASET);
    private static final Set<String> EXPERIMENT_NODE_TYPES = Set.of(
            PaperGraphSchema.TYPE_EXPERIMENT, PaperGraphSchema.TYPE_METRIC,
            PaperGraphSchema.TYPE_FINDING, PaperGraphSchema.TYPE_CONCLUSION);
    private static final Set<String> LIMITATION_NODE_TYPES = Set.of(
            PaperGraphSchema.TYPE_LIMITATION, PaperGraphSchema.TYPE_FUTURE_DIRECTION);
    private static final Set<String> ACHIEVEMENT_NODE_TYPES = Set.of(
            PaperGraphSchema.TYPE_FINDING, PaperGraphSchema.TYPE_CONCLUSION,
            PaperGraphSchema.TYPE_IMPROVEMENT);

    private final PaperService paperService;
    private final PaperGraphFormalMapper formalMapper;
    private final PaperGraphFormalNodeMapper formalNodeMapper;
    private final PaperGraphFormalEvidenceMapper formalEvidenceMapper;
    private final CrossPaperEntityMapper entityMapper;
    private final CrossPaperMappingMapper mappingMapper;
    private final CrossPaperMatchService matchService;
    private final AnalysisReportService reportService;
    private final EffectiveModelResolver modelResolver;
    private final PromptTemplates promptTemplates;
    private final ResearchRelationService researchRelationService;

    public CrossPaperReportService(PaperService paperService,
                                   PaperGraphFormalMapper formalMapper,
                                   PaperGraphFormalNodeMapper formalNodeMapper,
                                   PaperGraphFormalEvidenceMapper formalEvidenceMapper,
                                   CrossPaperEntityMapper entityMapper,
                                   CrossPaperMappingMapper mappingMapper,
                                   CrossPaperMatchService matchService,
                                   AnalysisReportService reportService,
                                   EffectiveModelResolver modelResolver,
                                   PromptTemplates promptTemplates,
                                   ResearchRelationService researchRelationService) {
        this.paperService = paperService;
        this.formalMapper = formalMapper;
        this.formalNodeMapper = formalNodeMapper;
        this.formalEvidenceMapper = formalEvidenceMapper;
        this.entityMapper = entityMapper;
        this.mappingMapper = mappingMapper;
        this.matchService = matchService;
        this.reportService = reportService;
        this.modelResolver = modelResolver;
        this.promptTemplates = promptTemplates;
        this.researchRelationService = researchRelationService;
    }

    public ReportResponse generate(Long projectId, List<Long> paperIds, Long userId, String roleCode) {
        if (paperIds == null || paperIds.size() < 2) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "至少选择 2 篇文献进行比较");
        }
        if (paperIds.size() > MAX_PAPERS) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                    "一次最多比较 " + MAX_PAPERS + " 篇文献");
        }
        List<Snapshot> snapshots = new ArrayList<>();
        for (Long paperId : paperIds) {
            snapshots.add(loadSnapshot(projectId, paperId, userId, roleCode));
        }
        // 比较报告直接复用跨论文知识关联索引；若所选论文尚未完成匹配则先触发现有增量任务
        matchService.ensureMappingsForPapers(projectId, userId, roleCode, paperIds);
        List<SharedGroup> groups = buildSharedGroups(projectId, paperIds, snapshots);
        // 复用已保存的重要研究关系（未过期、双方证据充分、未驳回），用于方法演进分析
        List<ReportResearchRelation> researchRelations =
                researchRelationService.listEffectiveRelationsForReport(projectId, paperIds);

        String systemPrompt = promptTemplates.crossPaperReport();
        String userPrompt = buildReportPrompt(snapshots, groups, researchRelations);
        EffectiveModelResolver.ResolvedModel model = null;
        String modelName = "知识图谱结构化对比";
        try {
            model = modelResolver.resolve(userId, null, projectId, null);
            if (model != null && model.modelName() != null && !model.modelName().isBlank()) {
                modelName = model.modelName();
            }
        } catch (RuntimeException ex) {
            log.warn("解析多文献比较报告模型失败，将使用图谱结构化对比 projectId={}: {}",
                    projectId, ex.getMessage());
        }
        Map<String, Object> parsed = null;
        boolean modelFallback = false;
        if (model == null) {
            modelFallback = true;
        } else {
            ModelCallContext.open(userId, null, null, "SUMMARIZE");
            try {
                for (int attempt = 1; attempt <= MAX_MODEL_ATTEMPTS; attempt++) {
                    try {
                        String raw = model.client().complete(systemPrompt, userPrompt);
                        parsed = parseJsonObject(raw);
                        if (parsed != null) {
                            break;
                        }
                        log.warn("多文献比较报告第 {} 次输出无法解析 projectId={}", attempt, projectId);
                    } catch (RuntimeException ex) {
                        log.warn("多文献比较报告第 {} 次模型调用失败 projectId={}: {}",
                                attempt, projectId, ex.getMessage());
                    }
                }
            } finally {
                ModelCallContext.clear();
            }
            if (parsed == null) {
                modelFallback = true;
            }
        }
        if (parsed == null) {
            parsed = Map.of();
        }

        Map<String, Object> content = buildReportContent(parsed, snapshots, groups, researchRelations, modelFallback);
        String joined = snapshots.stream()
                .map(item -> "《" + safe(item.paper().getTitle()) + "》")
                .reduce((left, right) -> left + "、" + right)
                .orElse("多篇文献");
        AnalysisReport saved = reportService.saveAuto(userId, projectId, "PAPER_COMPARE",
                "多文献比较：" + joined, paperIds, content, modelName);
        return reportService.get(saved.getId(), userId);
    }

    // ------------------------------------------------------------------ 图谱快照

    private Snapshot loadSnapshot(Long projectId, Long paperId, Long userId, String roleCode) {
        Paper paper = paperService.requireAccessibleInProject(projectId, paperId, userId, roleCode);
        if (!"COMPLETED".equals(paper.getParseStatus())) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                    "文献《" + safe(paper.getTitle()) + "》尚未解析完成，请取消选择后再生成");
        }
        List<PaperGraphFormal> formals = formalMapper.selectList(new LambdaQueryWrapper<PaperGraphFormal>()
                .eq(PaperGraphFormal::getProjectId, projectId)
                .eq(PaperGraphFormal::getPaperId, paperId)
                .eq(PaperGraphFormal::getStatus, "ACTIVE")
                .eq(PaperGraphFormal::getDeleted, 0L)
                .orderByDesc(PaperGraphFormal::getId)
                .last("LIMIT 1"));
        if (formals.isEmpty()) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                    "文献《" + safe(paper.getTitle()) + "》尚未生成正式知识图谱，请先在单篇图谱中审核通过正式图谱后再生成比较报告");
        }
        PaperGraphFormal formal = formals.get(0);
        List<PaperGraphFormalNode> nodes = formalNodeMapper.selectList(
                new LambdaQueryWrapper<PaperGraphFormalNode>()
                        .eq(PaperGraphFormalNode::getFormalId, formal.getId())
                        .eq(PaperGraphFormalNode::getDeleted, 0L)
                        .orderByAsc(PaperGraphFormalNode::getSortOrder)
                        .orderByAsc(PaperGraphFormalNode::getId));
        List<PaperGraphFormalEvidence> evidences = formalEvidenceMapper.selectList(
                new LambdaQueryWrapper<PaperGraphFormalEvidence>()
                        .eq(PaperGraphFormalEvidence::getFormalId, formal.getId())
                        .eq(PaperGraphFormalEvidence::getDeleted, 0L)
                        .orderByAsc(PaperGraphFormalEvidence::getPageNumber)
                        .orderByAsc(PaperGraphFormalEvidence::getId));
        Map<Long, PaperGraphFormalNode> nodeById = new LinkedHashMap<>();
        for (PaperGraphFormalNode node : nodes) {
            nodeById.put(node.getId(), node);
        }
        Map<Long, List<PaperGraphFormalEvidence>> evidenceByNode = new LinkedHashMap<>();
        for (PaperGraphFormalEvidence evidence : evidences) {
            if (evidence.getNodeId() != null) {
                evidenceByNode.computeIfAbsent(evidence.getNodeId(), key -> new ArrayList<>())
                        .add(evidence);
            }
        }
        List<PaperGraphFormalNode> methodNodes = new ArrayList<>();
        List<PaperGraphFormalNode> dataNodes = new ArrayList<>();
        List<PaperGraphFormalNode> experimentNodes = new ArrayList<>();
        List<PaperGraphFormalNode> limitationNodes = new ArrayList<>();
        List<PaperGraphFormalNode> achievementNodes = new ArrayList<>();
        for (PaperGraphFormalNode node : nodes) {
            String type = upper(node.getKnowledgeType());
            if (isBoardOrRoot(type)) {
                continue;
            }
            if (METHOD_COMPARE_TYPES.contains(type)) {
                methodNodes.add(node);
            }
            if (DATA_NODE_TYPES.contains(type)) {
                dataNodes.add(node);
            }
            if (EXPERIMENT_NODE_TYPES.contains(type)) {
                experimentNodes.add(node);
            }
            if (LIMITATION_NODE_TYPES.contains(type)
                    || PaperGraphSchema.BOARD_LIMITATION.equalsIgnoreCase(node.getBoard())) {
                limitationNodes.add(node);
            }
            if (ACHIEVEMENT_NODE_TYPES.contains(type)) {
                achievementNodes.add(node);
            }
        }
        return new Snapshot(paper, formal, nodes, nodeById, evidenceByNode, evidences,
                methodNodes, dataNodes, experimentNodes, limitationNodes, achievementNodes);
    }

    private boolean isBoardOrRoot(String type) {
        return PaperGraphSchema.TYPE_PAPER.equals(type) || PaperGraphSchema.TYPE_BOARD.equals(type);
    }

    // ------------------------------------------------------------------ 跨论文共同研究方法

    private List<SharedGroup> buildSharedGroups(Long projectId, List<Long> paperIds,
                                                 List<Snapshot> snapshots) {
        Map<Long, Snapshot> snapshotByPaper = new LinkedHashMap<>();
        for (Snapshot snapshot : snapshots) {
            snapshotByPaper.put(snapshot.paper().getId(), snapshot);
        }
        List<CrossPaperMapping> mappings = mappingMapper.selectList(new LambdaQueryWrapper<CrossPaperMapping>()
                .eq(CrossPaperMapping::getProjectId, projectId)
                .in(CrossPaperMapping::getPaperId, paperIds)
                .eq(CrossPaperMapping::getDeleted, 0L)
                .orderByAsc(CrossPaperMapping::getId));
        if (mappings.isEmpty()) {
            return List.of();
        }
        List<CrossPaperEntity> entities = entityMapper.selectList(new LambdaQueryWrapper<CrossPaperEntity>()
                .eq(CrossPaperEntity::getProjectId, projectId)
                .eq(CrossPaperEntity::getDeleted, 0L));
        Map<Long, CrossPaperEntity> entityById = new LinkedHashMap<>();
        for (CrossPaperEntity entity : entities) {
            entityById.put(entity.getId(), entity);
        }
        Map<String, GroupBuilder> builders = new LinkedHashMap<>();
        for (CrossPaperMapping mapping : mappings) {
            Snapshot snapshot = snapshotByPaper.get(mapping.getPaperId());
            if (snapshot == null) {
                continue;
            }
            PaperGraphFormalNode node = snapshot.nodeById().get(mapping.getNodeId());
            if (node == null || !METHOD_COMPARE_TYPES.contains(upper(node.getKnowledgeType()))) {
                continue;
            }
            CrossPaperEntity entity = entityById.get(mapping.getEntityId());
            if (entity == null || !CrossPaperTextNormalizer.CATEGORY_METHOD
                    .equalsIgnoreCase(entity.getKnowledgeCategory())) {
                continue;
            }
            boolean familyGroup = false;
            CrossPaperEntity root = entity;
            if (entity.getParentEntityId() != null) {
                CrossPaperEntity parent = entityById.get(entity.getParentEntityId());
                if (parent != null && CrossPaperMatchService.LEVEL_FAMILY.equals(parent.getEntityLevel())) {
                    root = parent;
                    familyGroup = true;
                }
            } else if (CrossPaperMatchService.LEVEL_FAMILY.equals(entity.getEntityLevel())) {
                familyGroup = true;
            }
            String key = (familyGroup ? "family:" : "entity:") + root.getId();
            GroupBuilder builder = builders.get(key);
            if (builder == null) {
                builder = new GroupBuilder(key, root, familyGroup);
                builders.put(key, builder);
            }
            builder.membersByPaper.computeIfAbsent(mapping.getPaperId(), ignored -> new LinkedHashMap<>())
                    .putIfAbsent(node.getId(), node);
        }
        List<SharedGroup> groups = new ArrayList<>();
        for (GroupBuilder builder : builders.values()) {
            if (builder.membersByPaper.size() < 2) {
                continue;
            }
            List<SharedMember> members = new ArrayList<>();
            for (Long paperId : paperIds) {
                Map<Long, PaperGraphFormalNode> nodeMap = builder.membersByPaper.get(paperId);
                Snapshot snapshot = snapshotByPaper.get(paperId);
                if (nodeMap == null || nodeMap.isEmpty() || snapshot == null) {
                    continue;
                }
                List<PaperGraphFormalNode> memberNodes = new ArrayList<>(nodeMap.values());
                Set<String> natures = new LinkedHashSet<>();
                for (PaperGraphFormalNode node : memberNodes) {
                    String nature = methodNatureLabel(node.getMethodNature());
                    if (!nature.isBlank()) {
                        natures.add(nature);
                    }
                }
                members.add(new SharedMember(paperId, safe(snapshot.paper().getTitle()),
                        memberNodes, new ArrayList<>(natures)));
            }
            if (members.size() < 2) {
                continue;
            }
            String typeLabel = knowledgeTypeLabel(builder.root.getKnowledgeType())
                    + (builder.family ? "体系" : "");
            String relationType = builder.family ? "同一知识体系（版本/成员）" : "同一知识实体";
            groups.add(new SharedGroup(builder.key, builder.root.getCanonicalName(),
                    typeLabel, relationType, members));
        }
        return groups;
    }

    // ------------------------------------------------------------------ Prompt 构建

    private String buildReportPrompt(List<Snapshot> snapshots, List<SharedGroup> groups,
                                     List<ReportResearchRelation> researchRelations) {
        StringBuilder builder = new StringBuilder();
        builder.append("参与比较的论文：\n");
        for (Snapshot snapshot : snapshots) {
            builder.append("- paperId=").append(snapshot.paper().getId())
                    .append(" 《").append(safe(snapshot.paper().getTitle())).append("》");
            if (snapshot.paper().getPublicationYear() != null) {
                builder.append("（").append(snapshot.paper().getPublicationYear()).append("年）");
            }
            builder.append('\n');
        }
        builder.append("\n【跨论文共同知识关联（来自图谱映射索引，knowledgeKey 必须原样回显）】\n");
        if (groups.isEmpty()) {
            builder.append("（所选论文图谱间暂未识别到共同的研究方法实体或知识体系）\n");
        } else {
            for (SharedGroup group : groups) {
                builder.append("- knowledgeKey=").append(group.key())
                        .append(" | 共同知识=").append(safe(group.name()))
                        .append(" | 类型=").append(group.typeLabel())
                        .append(" | 关联类型=").append(group.relationType()).append('\n');
                for (SharedMember member : group.members()) {
                    builder.append("  * 论文").append(member.paperId())
                            .append("《").append(member.paperTitle()).append("》节点：");
                    List<String> nodeTexts = new ArrayList<>();
                    for (PaperGraphFormalNode node : member.nodes()) {
                        String nature = methodNatureLabel(node.getMethodNature());
                        nodeTexts.add("「" + safe(node.getTitle()) + "」"
                                + (nature.isBlank() ? "" : "（" + nature + "）"));
                    }
                    builder.append(String.join("、", nodeTexts)).append('\n');
                }
            }
        }
        builder.append("\n【已保存的重要研究关系（核心论文 ↔ 关联论文；用于方法演进分析，不得超出以下证据推断）】\n");
        if (researchRelations.isEmpty()) {
            builder.append("（所选论文之间暂无已保存且有效的跨论文研究关系；不得仅凭名称相同推断继承、改进或因果关系）\n");
        } else {
            for (ReportResearchRelation relation : researchRelations) {
                builder.append("- 核心论文 paperId=").append(relation.corePaperId())
                        .append("《").append(safe(relation.corePaperTitle())).append("》")
                        .append(" ↔ 关联论文 paperId=").append(relation.relatedPaperId())
                        .append("《").append(safe(relation.relatedPaperTitle())).append("》\n");
                builder.append("  关系类型=").append(safe(relation.relationLabel()))
                        .append("（").append(safe(relation.relationType())).append("）");
                if (relation.mainlineNodeTitle() != null && !relation.mainlineNodeTitle().isBlank()) {
                    builder.append(" | 对应方法节点=").append(relation.mainlineNodeTitle());
                }
                builder.append(" | 置信度=").append(confidenceLabel(relation.confidence()))
                        .append(" | 确认状态=").append(confirmStatusLabel(relation.confirmStatus())).append('\n');
                if (relation.coreObject() != null && !relation.coreObject().isBlank()) {
                    builder.append("  核心论文侧对象：").append(trimText(relation.coreObject(), 180)).append('\n');
                }
                if (relation.relatedObject() != null && !relation.relatedObject().isBlank()) {
                    builder.append("  关联论文侧对象：").append(trimText(relation.relatedObject(), 180)).append('\n');
                }
                if (relation.explanation() != null && !relation.explanation().isBlank()) {
                    builder.append("  关系说明：").append(trimText(relation.explanation(), 260)).append('\n');
                }
                appendRelationEvidence(builder, "核心论文证据", relation.corePage(), relation.coreEvidence());
                appendRelationEvidence(builder, "关联论文证据", relation.relatedPage(), relation.relatedEvidence());
            }
        }
        builder.append("\n【各论文知识图谱内容（仅可依据以下节点与证据分析）】\n");
        for (Snapshot snapshot : snapshots) {
            builder.append("\n=== 论文 paperId=").append(snapshot.paper().getId())
                    .append("《").append(safe(snapshot.paper().getTitle())).append("》 ===\n");
            appendNodeSection(builder, "研究方法（模型/算法/技术）图谱节点", snapshot,
                    snapshot.methodNodes(), 14, 240, 160);
            appendNodeSection(builder, "数据处理相关图谱节点（数据集/预处理/增强/划分等）", snapshot,
                    snapshot.dataNodes(), 10, 220, 140);
            appendNodeSection(builder, "实验技术与结果图谱节点（实验设计/指标/发现/结论）", snapshot,
                    snapshot.experimentNodes(), 12, 240, 150);
            appendNodeSection(builder, "不足与局限图谱节点（作者明确指出与 AI 分析）", snapshot,
                    snapshot.limitationNodes(), 10, 220, 150);
        }
        builder.append("\n请严格依据以上图谱节点、原文证据、已保存研究关系与共同知识关联输出 JSON 比较报告。");
        return builder.toString();
    }

    private void appendRelationEvidence(StringBuilder builder, String label, Integer page, String evidence) {
        if (evidence == null || evidence.isBlank()) {
            return;
        }
        builder.append("  ").append(label).append("[");
        builder.append(page == null ? "页码未知" : "第" + page + "页");
        builder.append("]：").append(trimText(evidence, 200)).append('\n');
    }

    private String confidenceLabel(String confidence) {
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

    private String confirmStatusLabel(String status) {
        if (status == null) {
            return "待确认";
        }
        return switch (status.trim().toUpperCase(Locale.ROOT)) {
            case "CONFIRMED" -> "已确认";
            case "REJECTED" -> "已驳回";
            default -> "待确认";
        };
    }

    private void appendNodeSection(StringBuilder builder, String title, Snapshot snapshot,
                                   List<PaperGraphFormalNode> nodes, int maxNodes,
                                   int descriptionLimit, int evidenceLimit) {
        builder.append("【").append(title).append("】\n");
        if (nodes.isEmpty()) {
            builder.append("（图谱中未记录相关节点）\n");
            return;
        }
        int count = 0;
        for (PaperGraphFormalNode node : nodes) {
            if (count >= maxNodes) {
                break;
            }
            count++;
            builder.append("- [类型=").append(knowledgeTypeLabel(node.getKnowledgeType()));
            String nature = methodNatureLabel(node.getMethodNature());
            if (!nature.isBlank()) {
                builder.append(" | 方法性质=").append(nature);
            }
            String claim = claimNatureLabel(node.getClaimNature());
            if (!claim.isBlank()) {
                builder.append(" | 陈述性质=").append(claim);
            }
            builder.append(" | 名称=").append(safe(node.getTitle())).append("]\n");
            String description = joinNonBlank(node.getSummary(), node.getContent());
            if (!description.isBlank()) {
                builder.append("  说明：").append(trimText(description, descriptionLimit)).append('\n');
            }
            if (node.getAttributesJson() != null && !node.getAttributesJson().isBlank()
                    && !"{}".equals(node.getAttributesJson().trim())) {
                builder.append("  属性：").append(trimText(node.getAttributesJson(), 160)).append('\n');
            }
            List<PaperGraphFormalEvidence> nodeEvidences =
                    snapshot.evidenceByNode().getOrDefault(node.getId(), List.of());
            int evCount = 0;
            for (PaperGraphFormalEvidence evidence : nodeEvidences) {
                if (evCount >= 2) {
                    break;
                }
                String text = evidenceText(evidence);
                if (text.isBlank()) {
                    continue;
                }
                evCount++;
                builder.append("  证据[");
                builder.append(evidence.getPageNumber() == null ? "页码未知"
                        : "第" + evidence.getPageNumber() + "页");
                String evNature = evidenceNatureLabel(evidence.getEvidenceNature());
                if (!evNature.isBlank()) {
                    builder.append(" | ").append(evNature);
                }
                String level = evidenceLevelLabel(evidence.getEvidenceLevel());
                if (!level.isBlank()) {
                    builder.append(" | ").append(level);
                }
                builder.append("]：").append(trimText(text, evidenceLimit)).append('\n');
            }
        }
    }

    // ------------------------------------------------------------------ 报告内容组装

    private Map<String, Object> buildReportContent(Map<String, Object> parsed,
                                                   List<Snapshot> snapshots,
                                                   List<SharedGroup> groups,
                                                   List<ReportResearchRelation> researchRelations,
                                                   boolean modelFallback) {
        Map<String, Object> content = new LinkedHashMap<>();
        String basis = "本报告基于所选论文的正式知识图谱、跨论文知识关联索引与已保存的重要研究关系生成，未重新分析论文全文。共识别 "
                + groups.size() + " 个跨论文共同研究方法实体/体系、" + researchRelations.size() + " 条有效研究关系。";
        if (groups.isEmpty()) {
            basis += "所选论文图谱间暂未识别到关联的共同研究方法实体，以下重点对比各论文的方法、数据处理、实验技术、优缺点与局限。";
        }
        content.put("analysisBasis", basis);
        if (modelFallback) {
            content.put("graphNotice", "模型对比分析暂不可用，本报告已基于论文知识图谱、跨论文关联与已保存研究关系生成结构化对比数据。");
        }

        List<Map<String, Object>> commonMethods = buildCommonMethods(parsed, groups, snapshots);
        List<Map<String, Object>> dataComparison =
                buildNarrativeComparison(parsed.get("dataProcessing"), snapshots, true);
        List<Map<String, Object>> experimentComparison =
                buildNarrativeComparison(parsed.get("experimentTechniques"), snapshots, false);
        List<Map<String, Object>> prosCons = buildPaperProsCons(parsed, snapshots);
        List<Map<String, Object>> sources = buildSources(parsed, snapshots, content, researchRelations);

        // 面向阅读的正文结构：章节 → 子标题 → 要点列表，与单篇结构化分析报告的展示形式保持一致
        content.put("commonMethods", readableCommonMethods(commonMethods));
        content.put("researchRelations", readableResearchRelations(researchRelations));
        content.put("dataProcessingComparison", readableNarrative(dataComparison));
        content.put("experimentComparison", readableNarrative(experimentComparison));
        content.put("paperProsCons", readableProsCons(prosCons));
        content.put("overallSummary", buildOverallSummary(parsed, snapshots, groups, researchRelations, modelFallback));
        content.put("sources", readableSources(sources, snapshots));
        return content;
    }

    /**
     * 将已保存的研究关系整理为可读的“方法演进”章节：关系类型、双方对象、关系说明、确认状态与双方原文证据。
     */
    private Map<String, Object> readableResearchRelations(List<ReportResearchRelation> relations) {
        Map<String, Object> result = new LinkedHashMap<>();
        if (relations == null || relations.isEmpty()) {
            result.put("【说明】", List.of("所选论文之间暂无已保存且有效的跨论文研究关系；本报告不据此推断方法继承、改进或因果关系。"));
            return result;
        }
        int index = 0;
        Set<String> usedHeadings = new LinkedHashSet<>();
        for (ReportResearchRelation relation : relations) {
            index++;
            String coreTitle = relation.corePaperTitle() == null || relation.corePaperTitle().isBlank()
                    ? "未命名论文" : relation.corePaperTitle().trim();
            String relatedTitle = relation.relatedPaperTitle() == null || relation.relatedPaperTitle().isBlank()
                    ? "未命名论文" : relation.relatedPaperTitle().trim();
            String label = relation.relationLabel() == null || relation.relationLabel().isBlank()
                    ? relation.relationType() : relation.relationLabel();
            String heading = "【" + safe(label) + "｜核心《" + coreTitle + "》 ↔ 关联《" + relatedTitle + "》】";
            if (usedHeadings.contains(heading)) {
                heading = heading + "（" + index + "）";
            }
            usedHeadings.add(heading);
            List<String> lines = new ArrayList<>();
            StringBuilder meta = new StringBuilder();
            meta.append("核心论文：").append(safe(relation.corePaperTitle()))
                    .append("；关联论文：").append(safe(relation.relatedPaperTitle()));
            if (relation.mainlineNodeTitle() != null && !relation.mainlineNodeTitle().isBlank()) {
                meta.append("；对应核心方法节点：").append(relation.mainlineNodeTitle().trim());
            }
            meta.append("；置信度：").append(confidenceLabel(relation.confidence()));
            meta.append("；确认状态：").append(confirmStatusLabel(relation.confirmStatus()));
            if (!"CONFIRMED".equalsIgnoreCase(relation.confirmStatus())) {
                meta.append("（该关系尚待人工确认，不得表述为已确认结论）");
            }
            lines.add(meta.toString());
            if (relation.coreObject() != null && !relation.coreObject().isBlank()) {
                lines.add("核心论文侧对应内容：" + relation.coreObject().trim());
            }
            if (relation.relatedObject() != null && !relation.relatedObject().isBlank()) {
                lines.add("关联论文侧对应内容：" + relation.relatedObject().trim());
            }
            lines.add("关系说明：" + (relation.explanation() == null || relation.explanation().isBlank()
                    ? "已保存结果未提供关系说明。" : relation.explanation().trim()));
            appendRelationLine(lines, "核心论文原文证据", relation.corePage(), relation.coreEvidence());
            appendRelationLine(lines, "关联论文原文证据", relation.relatedPage(), relation.relatedEvidence());
            result.put(heading, lines);
        }
        return result;
    }

    private void appendRelationLine(List<String> lines, String label, Integer page, String evidence) {
        if (evidence == null || evidence.isBlank()) {
            return;
        }
        String pageText = page == null ? "未记录页码" : "第" + page + "页";
        lines.add(label + "（" + pageText + "）：" + evidence.trim());
    }

    private Map<String, Object> readableCommonMethods(List<Map<String, Object>> items) {
        Map<String, Object> result = new LinkedHashMap<>();
        if (items.isEmpty()) {
            result.put("【说明】", List.of("所选论文图谱间暂未识别到共同的研究方法实体或知识体系。"));
            return result;
        }
        for (Map<String, Object> item : items) {
            String name = text(item.get("knowledgeName"));
            if (name == null || name.isBlank()) {
                name = "共同研究方法";
            }
            List<String> metaParts = new ArrayList<>();
            if (text(item.get("knowledgeType")) != null && !text(item.get("knowledgeType")).isBlank()) {
                metaParts.add(text(item.get("knowledgeType")).trim());
            }
            if (text(item.get("relationType")) != null && !text(item.get("relationType")).isBlank()) {
                metaParts.add(text(item.get("relationType")).trim());
            }
            String meta = String.join(" · ", metaParts);
            String heading = "【" + name.trim() + "】" + (meta.isBlank() ? "" : "（" + meta + "）");
            List<String> lines = new ArrayList<>();
            for (Map<String, Object> paper : asObjectList(item.get("papers"))) {
                StringBuilder line = new StringBuilder();
                Long paperId = longValue(paper.get("paperId"));
                String paperTitle = text(paper.get("paperTitle"));
                line.append("论文").append(paperId == null ? "" : paperId);
                if (paperTitle != null && !paperTitle.isBlank()) {
                    line.append("《").append(paperTitle.trim()).append("》");
                }
                line.append("：");
                String nodeTitle = text(paper.get("nodeTitle"));
                if (nodeTitle != null && !nodeTitle.isBlank()) {
                    line.append("图谱节点「").append(nodeTitle.trim()).append("」，");
                }
                String methodNature = text(paper.get("methodNature"));
                if (methodNature != null && !methodNature.isBlank()) {
                    line.append("方法性质：").append(methodNature.trim()).append("。");
                }
                appendClause(line, "在本文中的作用", text(paper.get("usage")));
                appendClause(line, "差异", text(paper.get("differences")));
                appendClause(line, "改进点", text(paper.get("improvements")));
                lines.add(line.toString());
            }
            String comparison = text(item.get("comparison"));
            if (comparison != null && !comparison.isBlank()) {
                lines.add("【对比结论】" + comparison.trim());
            }
            result.put(heading, lines);
        }
        return result;
    }

    private Map<String, Object> readableNarrative(List<Map<String, Object>> items) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (Map<String, Object> item : items) {
            String aspect = text(item.get("aspect"));
            if (aspect == null || aspect.isBlank()) {
                aspect = "对比方面";
            }
            String heading = "【" + aspect.trim() + "】";
            List<String> lines = new ArrayList<>();
            for (Map<String, Object> paper : asObjectList(item.get("papers"))) {
                StringBuilder line = new StringBuilder();
                Long paperId = longValue(paper.get("paperId"));
                String paperTitle = text(paper.get("paperTitle"));
                line.append("论文").append(paperId == null ? "" : paperId);
                if (paperTitle != null && !paperTitle.isBlank()) {
                    line.append("《").append(paperTitle.trim()).append("》");
                }
                line.append("：");
                String approach = text(paper.get("approach"));
                line.append(approach == null || approach.isBlank() ? "图谱中未明确说明" : approach.trim());
                appendClause(line, "差异", text(paper.get("differences")));
                appendClause(line, "改进点", text(paper.get("improvements")));
                lines.add(line.toString());
            }
            String comparison = text(item.get("comparison"));
            if (comparison != null && !comparison.isBlank()) {
                lines.add("【对比结论】" + comparison.trim());
            }
            result.put(heading, lines);
        }
        return result;
    }

    private Map<String, Object> readableProsCons(List<Map<String, Object>> items) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (Map<String, Object> item : items) {
            String paperTitle = text(item.get("paperTitle"));
            String heading = "《" + (paperTitle == null || paperTitle.isBlank() ? "未命名论文" : paperTitle.trim()) + "》";
            if (result.containsKey(heading)) {
                Long paperId = longValue(item.get("paperId"));
                heading = heading + "（文献 #" + (paperId == null ? "?" : paperId) + "）";
            }
            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("优点", nonEmptyOrPlaceholder(stringList(item.get("advantages")), "图谱中未明确说明明显优点"));
            detail.put("缺点", nonEmptyOrPlaceholder(stringList(item.get("disadvantages")), "图谱中未明确说明明显缺点"));
            detail.put("作者明确指出的局限",
                    nonEmptyOrPlaceholder(stringList(item.get("authorLimitations")), "图谱中未记录作者明确指出的局限"));
            detail.put("AI 分析的潜在局限",
                    nonEmptyOrPlaceholder(stringList(item.get("aiLimitations")), "图谱中未记录 AI 分析的潜在局限"));
            result.put(heading, detail);
        }
        return result;
    }

    private List<String> readableSources(List<Map<String, Object>> sources, List<Snapshot> snapshots) {
        Map<Long, String> titleByPaper = new LinkedHashMap<>();
        for (Snapshot snapshot : snapshots) {
            titleByPaper.put(snapshot.paper().getId(), safe(snapshot.paper().getTitle()));
        }
        List<String> result = new ArrayList<>();
        for (Map<String, Object> source : sources) {
            Long paperId = longValue(source.get("paperId"));
            StringBuilder line = new StringBuilder();
            line.append("论文").append(paperId == null ? "" : paperId);
            String title = paperId == null ? null : titleByPaper.get(paperId);
            if (title != null && !title.isBlank()) {
                line.append("《").append(title.trim()).append("》");
            }
            Integer pageNumber = intValue(source.get("pageNumber"));
            if (pageNumber != null) {
                line.append(" 第").append(pageNumber).append("页");
            }
            String nature = text(source.get("evidenceNature"));
            if (nature != null && !nature.isBlank()) {
                line.append("（").append(nature.trim()).append("）");
            }
            line.append("：").append(safe(text(source.get("evidenceText"))));
            result.add(line.toString());
        }
        return result;
    }

    private List<String> nonEmptyOrPlaceholder(List<String> items, String placeholder) {
        return items == null || items.isEmpty() ? List.of(placeholder) : items;
    }

    private void appendClause(StringBuilder builder, String label, String value) {
        if (value == null || value.isBlank()) {
            return;
        }
        builder.append(label).append("：").append(value.trim());
        char last = builder.charAt(builder.length() - 1);
        if (last != '。' && last != '；' && last != '！' && last != '？' && last != '.') {
            builder.append("。");
        }
    }

    private List<Map<String, Object>> buildCommonMethods(Map<String, Object> parsed,
                                                         List<SharedGroup> groups,
                                                         List<Snapshot> snapshots) {
        Map<Long, Snapshot> snapshotByPaper = new LinkedHashMap<>();
        for (Snapshot snapshot : snapshots) {
            snapshotByPaper.put(snapshot.paper().getId(), snapshot);
        }
        Map<String, SharedGroup> groupByKey = new LinkedHashMap<>();
        for (SharedGroup group : groups) {
            groupByKey.put(group.key(), group);
        }
        Map<String, Map<String, Object>> modelByKey = new LinkedHashMap<>();
        for (Map<String, Object> item : asObjectList(parsed.get("commonMethods"))) {
            String key = text(item.get("knowledgeKey"));
            if ((key == null || key.isBlank() || !groupByKey.containsKey(key.trim()))
                    && text(item.get("knowledgeName")) != null) {
                String nameKey = CrossPaperTextNormalizer.normalizeKey(text(item.get("knowledgeName")));
                for (SharedGroup group : groups) {
                    if (CrossPaperTextNormalizer.normalizeKey(group.name()).equals(nameKey)) {
                        key = group.key();
                        break;
                    }
                }
            }
            if (key != null && groupByKey.containsKey(key.trim())) {
                modelByKey.putIfAbsent(key.trim(), item);
            }
        }
        List<Map<String, Object>> result = new ArrayList<>();
        for (SharedGroup group : groups) {
            Map<String, Object> modelItem = modelByKey.get(group.key());
            Map<Long, Map<String, Object>> modelPapers = mapByPaperId(
                    modelItem == null ? null : modelItem.get("papers"));
            List<Map<String, Object>> paperItems = new ArrayList<>();
            for (SharedMember member : group.members()) {
                Map<String, Object> modelPaper = modelPapers.get(member.paperId());
                Snapshot snapshot = snapshotByPaper.get(member.paperId());
                List<String> nodeTitles = new ArrayList<>();
                for (PaperGraphFormalNode node : member.nodes()) {
                    nodeTitles.add(safe(node.getTitle()));
                }
                String fallbackUsage = describeNodes(member.nodes(), 120);
                String usage = modelText(modelPaper, "usage", fallbackUsage);
                String differences = modelText(modelPaper, "differences",
                        modelItem == null ? "图谱中已建立跨论文关联，模型未生成差异归纳，请结合原文证据对比"
                                : "图谱中未明确说明");
                String improvements = modelText(modelPaper, "improvements",
                        improvementsFallback(member));
                Map<String, Object> paperItem = new LinkedHashMap<>();
                paperItem.put("paperId", member.paperId());
                paperItem.put("paperTitle", member.paperTitle());
                paperItem.put("nodeTitle", String.join("、", nodeTitles));
                paperItem.put("methodNature",
                        member.methodNatureLabels().isEmpty()
                                ? "图谱未标注" : String.join("、", member.methodNatureLabels()));
                paperItem.put("usage", usage);
                paperItem.put("differences", differences);
                paperItem.put("improvements", improvements);
                List<Map<String, Object>> evidenceItems = snapshot == null ? List.of()
                        : evidenceItemsForNodes(snapshot, member.nodes(), 3, 240);
                if (!evidenceItems.isEmpty()) {
                    paperItem.put("evidenceItems", evidenceItems);
                }
                paperItems.add(paperItem);
            }
            Map<String, Object> groupItem = new LinkedHashMap<>();
            groupItem.put("knowledgeName", group.name());
            groupItem.put("knowledgeType", group.typeLabel());
            groupItem.put("relationType", group.relationType());
            groupItem.put("papers", paperItems);
            String comparison = modelItem == null ? null : text(modelItem.get("summary"));
            if (comparison == null || comparison.isBlank()) {
                comparison = modelItem == null
                        ? "图谱中存在该跨论文共同研究方法关联，模型未返回进一步对比结论，请结合各论文节点与原文证据判断差异与改进。"
                        : "图谱中未明确说明";
            }
            groupItem.put("comparison", trimmed(comparison, 800));
            result.add(groupItem);
        }
        return result;
    }

    private String improvementsFallback(SharedMember member) {
        if (member.methodNatureLabels().contains(methodNatureLabel(PaperGraphSchema.METHOD_IMPROVED))) {
            return "图谱将该方法标注为「改进已有」，模型未生成具体改进点，请结合原文证据核对";
        }
        return "图谱中未明确说明改进点";
    }

    private List<Map<String, Object>> buildNarrativeComparison(Object rawSection,
                                                                 List<Snapshot> snapshots,
                                                                 boolean dataSection) {
        List<Map<String, Object>> result = new ArrayList<>();
        for (Map<String, Object> item : asObjectList(rawSection)) {
            Map<String, Object> normalized = buildNarrativeItem(item, snapshots, dataSection);
            if (normalized != null) {
                result.add(normalized);
            }
        }
        if (result.isEmpty()) {
            result.add(fallbackNarrativeItem(snapshots, dataSection));
        }
        return result;
    }

    private Map<String, Object> buildNarrativeItem(Map<String, Object> item,
                                                   List<Snapshot> snapshots,
                                                   boolean dataSection) {
        String aspect = text(item.get("aspect"));
        if (aspect == null || aspect.isBlank()) {
            aspect = dataSection ? "数据集与数据处理" : "实验设计与实验技术";
        }
        Map<Long, Map<String, Object>> modelPapers = mapByPaperId(item.get("papers"));
        List<Map<String, Object>> paperItems = new ArrayList<>();
        for (Snapshot snapshot : snapshots) {
            Map<String, Object> modelPaper = modelPapers.get(snapshot.paper().getId());
            List<PaperGraphFormalNode> topicNodes = dataSection
                    ? snapshot.dataNodes() : snapshot.experimentNodes();
            String fallbackApproach = describeNodes(topicNodes,
                    dataSection ? 150 : 150);
            if ("图谱中未明确说明".equals(fallbackApproach) && modelPaper == null) {
                fallbackApproach = dataSection ? "图谱中未明确说明数据处理做法" : "图谱中未明确说明实验技术做法";
            }
            Map<String, Object> paperItem = new LinkedHashMap<>();
            paperItem.put("paperId", snapshot.paper().getId());
            paperItem.put("paperTitle", safe(snapshot.paper().getTitle()));
            paperItem.put("approach", modelText(modelPaper, "approach", fallbackApproach));
            paperItem.put("differences", modelText(modelPaper, "differences", "图谱中未明确说明"));
            paperItem.put("improvements", modelText(modelPaper, "improvements", "图谱中未明确说明"));
            List<Map<String, Object>> evidenceItems =
                    evidenceItemsForNodes(snapshot, topicNodes, 2, 220);
            if (!evidenceItems.isEmpty()) {
                paperItem.put("evidenceItems", evidenceItems);
            }
            paperItems.add(paperItem);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("aspect", trimmed(aspect, 120));
        result.put("papers", paperItems);
        String summary = text(item.get("summary"));
        result.put("comparison", summary == null || summary.isBlank()
                ? "图谱中未明确说明" : trimmed(summary, 700));
        return result;
    }

    private Map<String, Object> fallbackNarrativeItem(List<Snapshot> snapshots, boolean dataSection) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("aspect", dataSection
                ? "数据集与数据处理做法（来自图谱节点）" : "实验设计与实验技术做法（来自图谱节点）");
        List<Map<String, Object>> paperItems = new ArrayList<>();
        for (Snapshot snapshot : snapshots) {
            List<PaperGraphFormalNode> topicNodes = dataSection
                    ? snapshot.dataNodes() : snapshot.experimentNodes();
            Map<String, Object> paperItem = new LinkedHashMap<>();
            paperItem.put("paperId", snapshot.paper().getId());
            paperItem.put("paperTitle", safe(snapshot.paper().getTitle()));
            paperItem.put("approach", describeNodes(topicNodes, 180));
            paperItem.put("differences", dataSection
                    ? "模型未生成数据处理的差异归纳，以下为各论文图谱节点对比"
                    : "模型未生成实验技术的差异归纳，以下为各论文图谱节点对比");
            paperItem.put("improvements", "模型未生成改进归纳，请结合各论文图谱节点与原文证据判断");
            List<Map<String, Object>> evidenceItems =
                    evidenceItemsForNodes(snapshot, topicNodes, 3, 220);
            if (!evidenceItems.isEmpty()) {
                paperItem.put("evidenceItems", evidenceItems);
            }
            paperItems.add(paperItem);
        }
        result.put("papers", paperItems);
        result.put("comparison", dataSection
                ? "模型未返回数据处理对比归纳，已列出各论文图谱中的数据集与数据处理节点供对照阅读。"
                : "模型未返回实验技术对比归纳，已列出各论文图谱中的实验设计、指标与结果节点供对照阅读。");
        return result;
    }

    private List<Map<String, Object>> buildPaperProsCons(Map<String, Object> parsed,
                                                         List<Snapshot> snapshots) {
        Map<Long, Map<String, Object>> modelByPaper = mapByPaperId(parsed.get("paperProsCons"));
        List<Map<String, Object>> result = new ArrayList<>();
        for (Snapshot snapshot : snapshots) {
            Long paperId = snapshot.paper().getId();
            Map<String, Object> modelPaper = modelByPaper.get(paperId);
            List<String> advantages = stringList(modelPaper == null ? null : modelPaper.get("advantages"));
            List<String> disadvantages = stringList(modelPaper == null ? null : modelPaper.get("disadvantages"));
            List<String> graphAuthorLimitations = new ArrayList<>();
            List<String> graphAiLimitations = new ArrayList<>();
            for (PaperGraphFormalNode node : snapshot.limitationNodes()) {
                String text = describeNode(node, 160);
                if (PaperGraphSchema.CLAIM_AI.equalsIgnoreCase(node.getClaimNature())) {
                    graphAiLimitations.add(text);
                } else {
                    graphAuthorLimitations.add(text);
                }
            }
            List<String> modelAuthor = stringList(modelPaper == null ? null : modelPaper.get("authorLimitations"));
            List<String> modelAi = stringList(modelPaper == null ? null : modelPaper.get("aiLimitations"));
            List<String> authorLimitations = !graphAuthorLimitations.isEmpty()
                    ? graphAuthorLimitations : !modelAuthor.isEmpty()
                    ? modelAuthor : List.of("图谱中未记录作者明确指出的局限");
            List<String> aiLimitations = !graphAiLimitations.isEmpty()
                    ? graphAiLimitations : !modelAi.isEmpty()
                    ? modelAi : List.of("图谱中未记录 AI 分析的潜在局限");
            if (advantages.isEmpty()) {
                advantages = deriveAdvantages(snapshot);
            }
            if (disadvantages.isEmpty()) {
                disadvantages = deriveDisadvantages(authorLimitations, aiLimitations);
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("paperId", paperId);
            item.put("paperTitle", safe(snapshot.paper().getTitle()));
            item.put("advantages", limitList(advantages, 6, 300));
            item.put("disadvantages", limitList(disadvantages, 6, 300));
            item.put("authorLimitations", limitList(authorLimitations, 8, 300));
            item.put("aiLimitations", limitList(aiLimitations, 8, 300));
            List<Map<String, Object>> evidenceItems = new ArrayList<>();
            evidenceItems.addAll(evidenceItemsForNodes(snapshot, snapshot.limitationNodes(), 3, 220));
            evidenceItems.addAll(evidenceItemsForNodes(snapshot, snapshot.achievementNodes(), 2, 220));
            if (!evidenceItems.isEmpty()) {
                item.put("evidenceItems", dedupeEvidenceItems(evidenceItems, 4));
            }
            result.add(item);
        }
        return result;
    }

    private List<String> deriveAdvantages(Snapshot snapshot) {
        List<String> advantages = new ArrayList<>();
        for (PaperGraphFormalNode node : snapshot.achievementNodes()) {
            if (advantages.size() >= 3) {
                break;
            }
            advantages.add(describeNode(node, 140));
        }
        if (advantages.isEmpty()) {
            for (PaperGraphFormalNode node : snapshot.methodNodes()) {
                if (advantages.size() >= 2) {
                    break;
                }
                if (PaperGraphSchema.METHOD_ORIGINAL.equalsIgnoreCase(node.getMethodNature())
                        || PaperGraphSchema.METHOD_IMPROVED.equalsIgnoreCase(node.getMethodNature())) {
                    advantages.add(describeNode(node, 140));
                }
            }
        }
        if (advantages.isEmpty()) {
            advantages = List.of("图谱中未明确说明明显优点");
        }
        return advantages;
    }

    private List<String> deriveDisadvantages(List<String> authorLimitations, List<String> aiLimitations) {
        List<String> result = new ArrayList<>();
        for (String item : authorLimitations) {
            if (result.size() >= 2) {
                break;
            }
            if (!"图谱中未记录作者明确指出的局限".equals(item)) {
                result.add(item);
            }
        }
        if (result.isEmpty()) {
            for (String item : aiLimitations) {
                if (result.size() >= 2) {
                    break;
                }
                if (!"图谱中未记录 AI 分析的潜在局限".equals(item)) {
                    result.add(item);
                }
            }
        }
        if (result.isEmpty()) {
            result = List.of("图谱中未明确说明明显缺点");
        }
        return result;
    }

    private String buildOverallSummary(Map<String, Object> parsed, List<Snapshot> snapshots,
                                       List<SharedGroup> groups,
                                       List<ReportResearchRelation> researchRelations,
                                       boolean modelFallback) {
        String summary = text(parsed.get("overallSummary"));
        if (summary != null && !summary.isBlank()) {
            return trimmed(summary, 1500);
        }
        StringBuilder builder = new StringBuilder();
        builder.append("本次比较基于 ").append(snapshots.size())
                .append(" 篇论文的正式知识图谱、跨论文关联索引与已保存研究关系（未重新分析全文）。");
        if (groups.isEmpty()) {
            builder.append("所选论文图谱间暂未识别到共同的模型/算法/技术实体；");
        } else {
            builder.append("识别到 ").append(groups.size()).append(" 个跨论文共同研究方法实体/体系：");
            List<String> names = new ArrayList<>();
            for (SharedGroup group : groups) {
                names.add(group.name());
            }
            builder.append(String.join("、", names)).append("；");
        }
        if (researchRelations != null && !researchRelations.isEmpty()) {
            builder.append("存在 ").append(researchRelations.size()).append(" 条已保存且证据充分的研究关系：");
            List<String> labels = new ArrayList<>();
            for (ReportResearchRelation relation : researchRelations) {
                String label = relation.relationLabel() == null || relation.relationLabel().isBlank()
                        ? relation.relationType() : relation.relationLabel();
                String item = "《" + safe(relation.corePaperTitle()) + "》↔《"
                        + safe(relation.relatedPaperTitle()) + "》" + safe(label);
                if (!"CONFIRMED".equalsIgnoreCase(relation.confirmStatus())) {
                    item += "（待确认）";
                }
                labels.add(item);
            }
            builder.append(String.join("；", labels)).append("；");
        } else {
            builder.append("所选论文间暂无已保存且有效的跨论文研究关系；");
        }
        builder.append("各论文在数据处理与实验技术上的差异与改进、各自优缺点及作者/AI 局限详见上文。");
        if (modelFallback) {
            builder.append("模型对比归纳暂不可用，以上结论仅汇总图谱结构化信息与已保存研究关系。");
        }
        return builder.toString();
    }

    // ------------------------------------------------------------------ 证据与来源

    private List<Map<String, Object>> buildSources(Map<String, Object> parsed, List<Snapshot> snapshots,
                                                   Map<String, Object> content,
                                                   List<ReportResearchRelation> researchRelations) {
        Map<Long, Snapshot> snapshotByPaper = new LinkedHashMap<>();
        for (Snapshot snapshot : snapshots) {
            snapshotByPaper.put(snapshot.paper().getId(), snapshot);
        }
        List<Map<String, Object>> sources = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (Map<String, Object> item : asObjectList(parsed.get("sources"))) {
            Long paperId = longValue(item.get("paperId"));
            Snapshot snapshot = paperId == null ? null : snapshotByPaper.get(paperId);
            if (snapshot == null) {
                continue;
            }
            String quote = text(item.get("evidenceText"));
            if (quote == null || quote.isBlank() || quote.trim().length() < 4) {
                continue;
            }
            Integer page = intValue(item.get("pageNumber"));
            PaperGraphFormalEvidence matched = findGroundedEvidence(snapshot, page, quote);
            if (matched == null) {
                continue;
            }
            String normalizedQuote = trimmed(quote.trim(), 200);
            String dedupKey = paperId + "|" + (matched.getPageNumber() == null ? "?" : matched.getPageNumber())
                    + "|" + normalizeForMatch(normalizedQuote);
            if (!seen.add(dedupKey)) {
                continue;
            }
            Map<String, Object> source = new LinkedHashMap<>();
            source.put("paperId", paperId);
            if (matched.getPageNumber() != null) {
                source.put("pageNumber", matched.getPageNumber());
            }
            String evidenceNature = evidenceNatureLabel(matched.getEvidenceNature());
            if (!evidenceNature.isBlank()) {
                source.put("evidenceNature", evidenceNature);
            }
            source.put("evidenceText", normalizedQuote);
            sources.add(source);
            if (sources.size() >= 30) {
                break;
            }
        }
        if (sources.isEmpty()) {
            for (Snapshot snapshot : snapshots) {
                if (sources.size() >= 12) {
                    break;
                }
                for (PaperGraphFormalNode node : snapshot.limitationNodes()) {
                    for (PaperGraphFormalEvidence evidence :
                            snapshot.evidenceByNode().getOrDefault(node.getId(), List.of())) {
                        if (sources.size() >= 12) {
                            break;
                        }
                        String evidenceText = evidenceText(evidence);
                        if (evidenceText.isBlank()) {
                            continue;
                        }
                        String dedupKey = snapshot.paper().getId() + "|"
                                + (evidence.getPageNumber() == null ? "?" : evidence.getPageNumber())
                                + "|" + normalizeForMatch(trimmed(evidenceText, 200));
                        if (!seen.add(dedupKey)) {
                            continue;
                        }
                        Map<String, Object> source = new LinkedHashMap<>();
                        source.put("paperId", snapshot.paper().getId());
                        if (evidence.getPageNumber() != null) {
                            source.put("pageNumber", evidence.getPageNumber());
                        }
                        String evidenceNature = evidenceNatureLabel(evidence.getEvidenceNature());
                        if (!evidenceNature.isBlank()) {
                            source.put("evidenceNature", evidenceNature);
                        }
                        source.put("evidenceText", trimmed(evidenceText, 200));
                        sources.add(source);
                    }
                }
            }
        }
        if (researchRelations != null) {
            for (ReportResearchRelation relation : researchRelations) {
                addRelationSource(sources, seen, relation.corePaperId(), relation.corePage(),
                        relation.coreEvidence());
                addRelationSource(sources, seen, relation.relatedPaperId(), relation.relatedPage(),
                        relation.relatedEvidence());
            }
        }
        return sources;
    }

    private void addRelationSource(List<Map<String, Object>> sources, Set<String> seen,
                                   Long paperId, Integer page, String evidence) {
        if (paperId == null || evidence == null || evidence.isBlank() || sources.size() >= 40) {
            return;
        }
        String trimmedText = trimmed(evidence.trim(), 200);
        String dedupKey = paperId + "|" + (page == null ? "?" : page) + "|" + normalizeForMatch(trimmedText);
        if (!seen.add(dedupKey)) {
            return;
        }
        Map<String, Object> source = new LinkedHashMap<>();
        source.put("paperId", paperId);
        if (page != null) {
            source.put("pageNumber", page);
        }
        source.put("evidenceNature", "直接证据");
        source.put("evidenceText", trimmedText);
        sources.add(source);
    }

    private PaperGraphFormalEvidence findGroundedEvidence(Snapshot snapshot, Integer page, String quote) {
        String normalizedQuote = normalizeForMatch(quote);
        if (normalizedQuote.length() < 4) {
            return null;
        }
        for (PaperGraphFormalEvidence evidence : snapshot.allEvidences()) {
            if (page != null && evidence.getPageNumber() != null && !page.equals(evidence.getPageNumber())) {
                continue;
            }
            String normalizedText = normalizeForMatch(evidenceText(evidence));
            if (normalizedText.isEmpty()) {
                continue;
            }
            if (normalizedText.contains(normalizedQuote) || normalizedQuote.contains(normalizedText)) {
                return evidence;
            }
        }
        return null;
    }

    private List<Map<String, Object>> evidenceItemsForNodes(Snapshot snapshot,
                                                            List<PaperGraphFormalNode> nodes,
                                                            int maxItems, int maxTextLength) {
        List<Map<String, Object>> result = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (PaperGraphFormalNode node : nodes) {
            for (PaperGraphFormalEvidence evidence :
                    snapshot.evidenceByNode().getOrDefault(node.getId(), List.of())) {
                if (result.size() >= maxItems) {
                    return result;
                }
                String text = evidenceText(evidence);
                if (text.isBlank()) {
                    continue;
                }
                String dedupKey = evidence.getPageNumber() + "|" + normalizeForMatch(text);
                if (!seen.add(dedupKey)) {
                    continue;
                }
                Map<String, Object> item = new LinkedHashMap<>();
                if (evidence.getPageNumber() != null) {
                    item.put("pageNumber", evidence.getPageNumber());
                }
                if (evidence.getSection() != null && !evidence.getSection().isBlank()) {
                    item.put("section", evidence.getSection());
                }
                String nature = evidenceNatureLabel(evidence.getEvidenceNature());
                if (!nature.isBlank()) {
                    item.put("evidenceNature", nature);
                }
                String level = evidenceLevelLabel(evidence.getEvidenceLevel());
                if (!level.isBlank()) {
                    item.put("evidenceLevel", level);
                }
                item.put("evidenceText", trimmed(text, maxTextLength));
                result.add(item);
            }
        }
        return result;
    }

    private List<Map<String, Object>> dedupeEvidenceItems(List<Map<String, Object>> items, int max) {
        List<Map<String, Object>> result = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (Map<String, Object> item : items) {
            if (result.size() >= max) {
                break;
            }
            String key = item.get("pageNumber") + "|" + normalizeForMatch(text(item.get("evidenceText")));
            if (seen.add(key)) {
                result.add(item);
            }
        }
        return result;
    }

    // ------------------------------------------------------------------ 工具与标签

    private String describeNodes(List<PaperGraphFormalNode> nodes, int maxLength) {
        if (nodes == null || nodes.isEmpty()) {
            return "图谱中未明确说明";
        }
        List<String> parts = new ArrayList<>();
        for (PaperGraphFormalNode node : nodes) {
            if (parts.size() >= 4) {
                break;
            }
            parts.add(describeNode(node, 100));
        }
        return trimmed(String.join("；", parts), maxLength);
    }

    private String describeNode(PaperGraphFormalNode node, int maxLength) {
        String title = safe(node.getTitle()).trim();
        String description = joinNonBlank(node.getSummary(), node.getContent());
        String nature = methodNatureLabel(node.getMethodNature());
        String claim = claimNatureLabel(node.getClaimNature());
        StringBuilder builder = new StringBuilder();
        builder.append(title);
        if (!nature.isBlank()) {
            builder.append("（").append(nature).append("）");
        }
        if (!claim.isBlank()) {
            builder.append("（").append(claim).append("）");
        }
        if (!description.isBlank()) {
            builder.append("：").append(trimText(description, 120));
        }
        return trimmed(builder.toString(), maxLength);
    }

    private String evidenceText(PaperGraphFormalEvidence evidence) {
        if (evidence.getEvidenceText() != null && !evidence.getEvidenceText().isBlank()) {
            return evidence.getEvidenceText().trim();
        }
        if (evidence.getReasoning() != null && !evidence.getReasoning().isBlank()) {
            return evidence.getReasoning().trim();
        }
        return "";
    }

    private Map<Long, Map<String, Object>> mapByPaperId(Object raw) {
        Map<Long, Map<String, Object>> result = new LinkedHashMap<>();
        for (Map<String, Object> item : asObjectList(raw)) {
            Long paperId = longValue(item.get("paperId"));
            if (paperId != null) {
                result.putIfAbsent(paperId, item);
            }
        }
        return result;
    }

    private String modelText(Map<String, Object> modelPaper, String key, String fallback) {
        if (modelPaper != null) {
            String value = text(modelPaper.get(key));
            if (value != null && !value.isBlank()) {
                return trimmed(value.trim(), 600);
            }
        }
        return fallback;
    }

    private List<String> stringList(Object raw) {
        List<String> result = new ArrayList<>();
        if (raw instanceof List<?> list) {
            for (Object item : list) {
                if (item instanceof String text && !text.isBlank()) {
                    result.add(text.trim());
                } else if (item instanceof Map<?, ?> map) {
                    Object textVal = map.get("text");
                    if (textVal != null && !String.valueOf(textVal).isBlank()) {
                        result.add(String.valueOf(textVal).trim());
                    }
                }
            }
        } else if (raw instanceof String text && !text.isBlank()) {
            result.add(text.trim());
        }
        return result;
    }

    private List<String> limitList(List<String> items, int max, int maxLength) {
        List<String> result = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (String item : items) {
            if (result.size() >= max) {
                break;
            }
            String normalized = trimmed(item.trim(), maxLength);
            if (!normalized.isBlank() && seen.add(normalized)) {
                result.add(normalized);
            }
        }
        return result;
    }

    private List<Map<String, Object>> asObjectList(Object raw) {
        List<Map<String, Object>> result = new ArrayList<>();
        if (raw instanceof List<?> list) {
            for (Object item : list) {
                if (item instanceof Map<?, ?> map) {
                    Map<String, Object> object = new LinkedHashMap<>();
                    for (Map.Entry<?, ?> entry : map.entrySet()) {
                        if (entry.getKey() != null) {
                            object.put(String.valueOf(entry.getKey()), entry.getValue());
                        }
                    }
                    result.add(object);
                }
            }
        }
        return result;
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

    private String normalizeForMatch(String text) {
        if (text == null) {
            return "";
        }
        return text.toLowerCase(Locale.ROOT)
                .replaceAll("[\\s\\p{Punct}，。；：、“”‘’（）《》【】]+", "");
    }

    private String knowledgeTypeLabel(String raw) {
        if (raw == null || raw.isBlank()) {
            return "知识节点";
        }
        return switch (raw.trim().toUpperCase(Locale.ROOT)) {
            case "PAPER" -> "论文";
            case "BOARD" -> "一级板块";
            case "BACKGROUND" -> "领域背景";
            case "PROBLEM" -> "现有问题";
            case "MOTIVATION" -> "研究动机";
            case "THEORY" -> "理论";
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

    private String methodNatureLabel(String raw) {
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

    private String claimNatureLabel(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        return switch (raw.trim().toUpperCase(Locale.ROOT)) {
            case PaperGraphSchema.CLAIM_AUTHOR -> "作者明确陈述";
            case PaperGraphSchema.CLAIM_AI -> "AI 分析";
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

    private String evidenceLevelLabel(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        return switch (raw.trim().toUpperCase(Locale.ROOT)) {
            case PaperGraphSchema.LEVEL_SUPPORTED -> "有证据支持";
            case PaperGraphSchema.LEVEL_TO_VERIFY -> "待进一步验证";
            default -> raw;
        };
    }

    private String text(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private String trimmed(String value, int max) {
        if (value == null) {
            return "";
        }
        String trimmed = value.trim();
        return trimmed.length() <= max ? trimmed : trimmed.substring(0, Math.max(max - 1, 1)) + "…";
    }

    private String trimText(String value, int max) {
        if (value == null) {
            return "";
        }
        String normalized = value.replaceAll("\\s+", " ").trim();
        return trimmed(normalized, max);
    }

    private String joinNonBlank(String left, String right) {
        boolean hasLeft = left != null && !left.isBlank();
        boolean hasRight = right != null && !right.isBlank();
        if (hasLeft && hasRight) {
            return left.trim() + "\n" + right.trim();
        }
        if (hasLeft) {
            return left.trim();
        }
        return hasRight ? right.trim() : "";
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

    private String upper(String value) {
        return value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
    }

    private String safe(String value) {
        return value == null ? "" : value;
    }

    private record Snapshot(Paper paper, PaperGraphFormal formal,
                            List<PaperGraphFormalNode> nodes,
                            Map<Long, PaperGraphFormalNode> nodeById,
                            Map<Long, List<PaperGraphFormalEvidence>> evidenceByNode,
                            List<PaperGraphFormalEvidence> allEvidences,
                            List<PaperGraphFormalNode> methodNodes,
                            List<PaperGraphFormalNode> dataNodes,
                            List<PaperGraphFormalNode> experimentNodes,
                            List<PaperGraphFormalNode> limitationNodes,
                            List<PaperGraphFormalNode> achievementNodes) {
    }

    private record SharedMember(Long paperId, String paperTitle,
                                List<PaperGraphFormalNode> nodes,
                                List<String> methodNatureLabels) {
    }

    private record SharedGroup(String key, String name, String typeLabel,
                               String relationType, List<SharedMember> members) {
    }

    private static final class GroupBuilder {
        private final String key;
        private final CrossPaperEntity root;
        private final boolean family;
        private final Map<Long, Map<Long, PaperGraphFormalNode>> membersByPaper = new LinkedHashMap<>();

        private GroupBuilder(String key, CrossPaperEntity root, boolean family) {
            this.key = key;
            this.root = root;
            this.family = family;
        }
    }
}
