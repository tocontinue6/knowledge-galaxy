package com.researchos.agent.tool;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.researchos.agent.evidence.EvidenceItem;
import com.researchos.graph.GraphExplorationService;
import com.researchos.graph.KnowledgeGraphService;
import com.researchos.graph.dto.CrossPaperExploreResponse;
import com.researchos.graph.dto.CrossPaperItemResponse;
import com.researchos.graph.dto.CrossPaperMatchResponse;
import com.researchos.graph.dto.GraphEdgeResponse;
import com.researchos.graph.dto.GraphNodeResponse;
import com.researchos.graph.dto.GraphPathEdgeResponse;
import com.researchos.graph.dto.GraphPathExploreResponse;
import com.researchos.graph.dto.GraphPathResponse;
import com.researchos.graph.dto.GraphQuery;
import com.researchos.graph.dto.KnowledgeGraphResponse;
import com.researchos.graph.dto.KnowledgeRelationDetailResponse;
import com.researchos.graph.dto.KnowledgeRelationResponse;
import com.researchos.knowledge.KnowledgeItem;
import com.researchos.knowledge.KnowledgeMatcher;
import com.researchos.knowledge.KnowledgeSource;
import com.researchos.knowledge.KnowledgeTypes;
import com.researchos.knowledge.dto.KnowledgeSourceResponse;
import com.researchos.knowledge.mapper.KnowledgeItemMapper;
import com.researchos.knowledge.mapper.KnowledgeSourceMapper;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 图谱只读工具集：实体检索、实体邻域、关系路径、关系详情、跨论文证据、实体证据。
 *
 * <p>全部复用现有图谱服务与证据表，不新增表、不改关系类型注册表；关系类型与标签原样透传，
 * 不做枚举收敛。实体既可用 knowledgeId 定位，也可用名称按项目内相关度解析，
 * 保证单轮计划也能直接调用。</p>
 */
@Component
public class GraphToolset {

    private static final int MAX_EDGES = 30;
    private static final int MAX_NODES = 30;
    private static final int MAX_RELATION_EVIDENCE = 8;
    private static final int MAX_CROSS_PAPER_PER_GROUP = 6;
    private static final int MAX_EVIDENCE_TEXT = 300;
    private static final int MAX_DESCRIPTION_TEXT = 300;
    private static final int MAX_CROSS_EVIDENCE = 10;
    private static final int NEIGHBORHOOD_LIMIT = 500;

    private final KnowledgeGraphService knowledgeGraphService;
    private final GraphExplorationService graphExplorationService;
    private final KnowledgeMatcher knowledgeMatcher;
    private final KnowledgeItemMapper knowledgeItemMapper;
    private final KnowledgeSourceMapper knowledgeSourceMapper;

    public GraphToolset(KnowledgeGraphService knowledgeGraphService,
                        GraphExplorationService graphExplorationService,
                        KnowledgeMatcher knowledgeMatcher,
                        KnowledgeItemMapper knowledgeItemMapper,
                        KnowledgeSourceMapper knowledgeSourceMapper) {
        this.knowledgeGraphService = knowledgeGraphService;
        this.graphExplorationService = graphExplorationService;
        this.knowledgeMatcher = knowledgeMatcher;
        this.knowledgeItemMapper = knowledgeItemMapper;
        this.knowledgeSourceMapper = knowledgeSourceMapper;
    }

    public List<AgentTool> tools() {
        return List.of(
                new AgentTool("search_entities", "实体检索",
                        "按关键词与类型检索项目内已审核知识实体", false, false,
                        List.of(ToolParam.text("query", true, 200, "检索词或实体名"),
                                ToolParam.text("knowledgeType", false, 32, "知识类型，未登记时忽略"),
                                ToolParam.number("limit", false, 1, 10, "返回条数，默认 5")), 2,
                        this::searchEntities),
                new AgentTool("get_entity_neighborhood", "实体邻域",
                        "读取实体 1-2 跳关系子图，保留完整关系语义与证据位置", false, false,
                        List.of(ToolParam.number("knowledgeId", false, 1, Integer.MAX_VALUE, "实体编号"),
                                ToolParam.text("entityName", false, 120, "实体名称，按项目内相关度解析"),
                                ToolParam.number("depth", false, 1, 2, "跳数，默认 1"),
                                ToolParam.text("relationType", false, 64, "关系类型或标签筛选，自由文本")), 2,
                        this::getEntityNeighborhood),
                new AgentTool("find_relation_paths", "关系路径",
                        "查找两个实体之间的可验证关系路径", false, false,
                        List.of(ToolParam.number("sourceId", false, 1, Integer.MAX_VALUE, "起点实体编号"),
                                ToolParam.text("sourceName", false, 120, "起点实体名称"),
                                ToolParam.number("targetId", false, 1, Integer.MAX_VALUE, "终点实体编号"),
                                ToolParam.text("targetName", false, 120, "终点实体名称"),
                                ToolParam.number("maxDepth", false, 2, 4, "最大深度，默认 3"),
                                ToolParam.number("maxPaths", false, 1, 3, "最多路径数，默认 3")), 1,
                        this::findRelationPaths),
                new AgentTool("get_relation_detail", "关系详情",
                        "读取单条关系的完整语义、置信度与多份原文证据", false, false,
                        List.of(ToolParam.number("relationId", true, 1, Integer.MAX_VALUE, "关系编号")), 2,
                        this::getRelationDetail),
                new AgentTool("explore_cross_paper", "跨论文证据",
                        "查询实体在其他论文中的提及、相关方法与不同结论", false, false,
                        List.of(ToolParam.number("knowledgeId", false, 1, Integer.MAX_VALUE, "实体编号"),
                                ToolParam.text("entityName", false, 120, "实体名称，按项目内相关度解析")), 1,
                        this::exploreCrossPaper),
                new AgentTool("list_entity_evidence", "实体证据",
                        "读取实体关联的原文证据与页码", false, false,
                        List.of(ToolParam.number("knowledgeId", false, 1, Integer.MAX_VALUE, "实体编号"),
                                ToolParam.text("entityName", false, 120, "实体名称，按项目内相关度解析"),
                                ToolParam.number("limit", false, 1, 8, "返回条数，默认 8")), 2,
                        this::listEntityEvidence));
    }

    private ToolResult searchEntities(ToolContext context, Map<String, Object> args) {
        String query = ToolArgs.text(args, "query");
        if (query == null) {
            query = context.getQuery();
        }
        if (query == null || query.isBlank()) {
            return ToolResult.fail("缺少检索词");
        }
        int limit = ToolArgs.intValue(args, "limit", 5, 1, 10);
        String type = ToolArgs.text(args, "knowledgeType");
        boolean typeFilter = type != null && KnowledgeTypes.isValid(type.toUpperCase(Locale.ROOT));
        List<Map<String, Object>> items = new ArrayList<>();
        for (KnowledgeMatcher.Match match : knowledgeMatcher.match(context.getProjectId(), query, 30)) {
            KnowledgeItem item = match.item();
            if (typeFilter && !type.equalsIgnoreCase(item.getKnowledgeType())) {
                continue;
            }
            items.add(map("knowledgeId", item.getId(), "title", safe(item.getTitle()),
                    "knowledgeType", safe(item.getKnowledgeType()),
                    "confidence", item.getConfidence(), "score", round(match.score())));
            if (items.size() >= limit) {
                break;
            }
        }
        return ToolResult.ok(map("hitCount", items.size(), "query", query), map("items", items));
    }

    private ToolResult getEntityNeighborhood(ToolContext context, Map<String, Object> args) {
        KnowledgeItem center = resolveEntity(context, args, "knowledgeId", "entityName");
        if (center == null) {
            return missingEntity(args, "knowledgeId", "entityName");
        }
        int depth = ToolArgs.intValue(args, "depth", 1, 1, 2);
        GraphQuery query = new GraphQuery(null, null, null, null, null, null,
                center.getId(), depth, NEIGHBORHOOD_LIMIT, false);
        KnowledgeGraphResponse graph = knowledgeGraphService.graph(context.getProjectId(),
                context.getUserId(), context.getRoleCode(), query);

        String relationFilter = ToolArgs.text(args, "relationType");
        List<GraphEdgeResponse> edges = graph.edges().stream()
                .filter(edge -> relationFilter == null
                        || containsIgnoreCase(edge.relationType(), relationFilter)
                        || containsIgnoreCase(edge.label(), relationFilter))
                .limit(MAX_EDGES)
                .toList();
        List<Map<String, Object>> edgeViews = edges.stream().map(this::edgeView).toList();
        List<Map<String, Object>> nodeViews = graph.nodes().stream().limit(MAX_NODES)
                .map(this::nodeView).toList();
        Map<Long, String> titles = new HashMap<>();
        graph.nodes().forEach(node -> titles.put(node.id(), safe(node.title())));
        context.addEvidenceItems(edges.stream().map(edge -> relationItem(edge, titles)).toList());
        boolean truncated = graph.truncated() || graph.edges().size() > MAX_EDGES
                || graph.nodes().size() > MAX_NODES;
        return ToolResult.ok(map("centerId", center.getId(), "nodeCount", nodeViews.size(),
                        "edgeCount", edgeViews.size(), "truncated", truncated),
                map("center", center.getId(), "nodes", nodeViews, "edges", edgeViews));
    }

    private ToolResult findRelationPaths(ToolContext context, Map<String, Object> args) {
        KnowledgeItem source = resolveEntity(context, args, "sourceId", "sourceName");
        KnowledgeItem target = resolveEntity(context, args, "targetId", "targetName");
        if (source == null || target == null) {
            return missingEntity(args, "sourceId", "sourceName");
        }
        int maxDepth = ToolArgs.intValue(args, "maxDepth", 3, 2, 4);
        int maxPaths = ToolArgs.intValue(args, "maxPaths", 3, 1, 3);
        GraphPathExploreResponse response = graphExplorationService.paths(context.getProjectId(),
                source.getId(), target.getId(), maxDepth, maxPaths,
                context.getUserId(), context.getRoleCode());
        List<Map<String, Object>> paths = response.paths().stream().map(this::pathView).toList();
        List<Map<String, Object>> nodes = response.nodes().stream()
                .map(node -> map("knowledgeId", node.id(), "title", safe(node.title()),
                        "knowledgeType", safe(node.knowledgeType())))
                .toList();
        return ToolResult.ok(map("pathCount", paths.size(), "truncated", response.truncated()),
                map("sourceId", source.getId(), "targetId", target.getId(),
                        "nodes", nodes, "paths", paths));
    }

    private ToolResult getRelationDetail(ToolContext context, Map<String, Object> args) {
        Long relationId = ToolArgs.longValue(args, "relationId");
        if (relationId == null) {
            return ToolResult.fail("缺少 relationId");
        }
        KnowledgeRelationDetailResponse detail = knowledgeGraphService.relationDetail(relationId,
                context.getUserId(), context.getRoleCode());
        KnowledgeRelationResponse relation = detail.relation();
        List<Map<String, Object>> evidences = detail.evidence().stream()
                .limit(MAX_RELATION_EVIDENCE)
                .map(this::sourceView)
                .toList();
        context.addEvidenceItems(List.of(relationItem(relation)));
        context.addEvidenceItems(detail.evidence().stream()
                .limit(MAX_RELATION_EVIDENCE)
                .map(this::evidenceItem)
                .toList());
        return ToolResult.ok(map("relationId", relation.id(),
                        "relationType", safe(relation.relationType()),
                        "label", safe(relation.label()),
                        "evidenceCount", detail.evidence().size()),
                map("relation", relationView(relation), "evidences", evidences));
    }

    private ToolResult exploreCrossPaper(ToolContext context, Map<String, Object> args) {
        KnowledgeItem entity = resolveEntity(context, args, "knowledgeId", "entityName");
        if (entity == null) {
            return missingEntity(args, "knowledgeId", "entityName");
        }
        CrossPaperExploreResponse response = graphExplorationService.crossPaper(context.getProjectId(),
                entity.getId(), context.getUserId(), context.getRoleCode());
        int paperCount = 0;
        List<Map<String, Object>> groups = new ArrayList<>();
        List<EvidenceItem> crossEvidence = new ArrayList<>();
        for (var group : response.groups()) {
            List<CrossPaperItemResponse> papers = group.papers().stream()
                    .limit(MAX_CROSS_PAPER_PER_GROUP)
                    .toList();
            paperCount += papers.size();
            for (CrossPaperItemResponse paper : papers) {
                for (CrossPaperMatchResponse match : paper.matches()) {
                    if (crossEvidence.size() >= MAX_CROSS_EVIDENCE) {
                        break;
                    }
                    crossEvidence.add(crossPaperItem(response.title(), match));
                }
            }
            groups.add(map("key", safe(group.key()), "label", safe(group.label()),
                    "description", safe(group.description()),
                    "papers", papers.stream().map(this::crossPaperItemView).toList()));
        }
        context.addEvidenceItems(crossEvidence);
        return ToolResult.ok(map("groupCount", groups.size(), "paperCount", paperCount,
                        "scopeNote", safe(response.scopeNote())),
                map("knowledgeId", entity.getId(), "title", safe(entity.getTitle()), "groups", groups));
    }

    private ToolResult listEntityEvidence(ToolContext context, Map<String, Object> args) {
        KnowledgeItem entity = resolveEntity(context, args, "knowledgeId", "entityName");
        if (entity == null) {
            return missingEntity(args, "knowledgeId", "entityName");
        }
        int limit = ToolArgs.intValue(args, "limit", 8, 1, 8);
        List<KnowledgeSource> sources = knowledgeSourceMapper.selectList(
                new LambdaQueryWrapper<KnowledgeSource>()
                        .eq(KnowledgeSource::getKnowledgeId, entity.getId())
                        .eq(KnowledgeSource::getDeleted, 0L)
                        .orderByAsc(KnowledgeSource::getId)
                        .last("LIMIT " + limit));
        List<Map<String, Object>> evidences = sources.stream()
                .map(source -> sourceView(KnowledgeSourceResponse.from(source)))
                .toList();
        context.addEvidenceItems(sources.stream().map(this::evidenceItem).toList());
        return ToolResult.ok(map("knowledgeId", entity.getId(), "count", evidences.size()),
                map("evidences", evidences));
    }

    /** 实体定位：优先按编号，其次按名称在当前项目已审核知识中取相关度最高项 */
    private KnowledgeItem resolveEntity(ToolContext context, Map<String, Object> args,
                                        String idKey, String nameKey) {
        Long knowledgeId = ToolArgs.longValue(args, idKey);
        if (knowledgeId != null) {
            KnowledgeItem item = knowledgeItemMapper.selectById(knowledgeId);
            if (item == null || (item.getDeleted() != null && item.getDeleted() != 0L)) {
                return null;
            }
            return context.getProjectId() != null
                    && context.getProjectId().equals(item.getProjectId()) ? item : null;
        }
        String name = ToolArgs.text(args, nameKey);
        if (name == null) {
            return null;
        }
        List<KnowledgeMatcher.Match> matches = knowledgeMatcher.match(context.getProjectId(), name, 3);
        return matches.isEmpty() ? null : matches.get(0).item();
    }

    private ToolResult missingEntity(Map<String, Object> args, String idKey, String nameKey) {
        boolean hasRef = ToolArgs.longValue(args, idKey) != null || ToolArgs.text(args, nameKey) != null;
        return ToolResult.fail(hasRef ? "未在当前项目找到匹配实体" : "缺少实体编号或名称");
    }

    private EvidenceItem relationItem(GraphEdgeResponse edge, Map<Long, String> titles) {
        Map<String, Object> meta = relationMeta(edge.sourceId(), edge.targetId(),
                titles.get(edge.sourceId()), titles.get(edge.targetId()), edge.relationType(),
                edge.label(), edge.description(), edge.judgmentType(), edge.reviewStatus());
        return new EvidenceItem(EvidenceItem.Kind.RELATION, edge.id(), edge.paperId(),
                edge.evidenceChunkId(), null, edge.id(), edge.evidencePage(),
                safe(titles.get(edge.sourceId())), safe(edge.evidenceText()),
                confidence(edge.confidence()), meta);
    }

    private EvidenceItem relationItem(KnowledgeRelationResponse relation) {
        Map<String, Object> meta = relationMeta(relation.sourceKnowledgeId(),
                relation.targetKnowledgeId(), relation.sourceTitle(), relation.targetTitle(),
                relation.relationType(), relation.label(), relation.description(),
                relation.judgmentType(), relation.reviewStatus());
        return new EvidenceItem(EvidenceItem.Kind.RELATION, relation.id(), relation.paperId(),
                relation.evidenceChunkId(), null, relation.id(), relation.evidencePage(),
                safe(relation.sourceTitle()), safe(relation.evidenceText()),
                confidence(relation.confidence()), meta);
    }

    private EvidenceItem evidenceItem(KnowledgeSourceResponse source) {
        return new EvidenceItem(EvidenceItem.Kind.RELATION_EVIDENCE, source.id(), source.paperId(),
                source.chunkId(), source.knowledgeId(), source.relationId(), source.pageNumber(),
                "", safe(source.evidenceText()), confidence(source.confidence()),
                Map.of("evidenceType", safe(source.evidenceType()),
                        "reviewStatus", safe(source.reviewStatus())));
    }

    private EvidenceItem evidenceItem(KnowledgeSource source) {
        return new EvidenceItem(EvidenceItem.Kind.RELATION_EVIDENCE, source.getId(),
                source.getPaperId(), source.getChunkId(), source.getKnowledgeId(),
                source.getRelationId(), source.getPageNumber(), "",
                safe(source.getEvidenceText()), confidence(source.getConfidence()),
                Map.of("evidenceType", safe(source.getEvidenceType()),
                        "reviewStatus", safe(source.getReviewStatus())));
    }

    private EvidenceItem crossPaperItem(String focalTitle, CrossPaperMatchResponse match) {
        if (match.relationId() != null) {
            Map<String, Object> meta = relationMeta(null, null, safe(match.knowledgeTitle()),
                    safe(focalTitle), match.relationType(), "", "", match.judgmentType(),
                    match.reviewStatus());
            return new EvidenceItem(EvidenceItem.Kind.RELATION, match.relationId(),
                    match.paperId(), match.evidenceChunkId(), match.knowledgeId(),
                    match.relationId(), match.evidencePage(), safe(match.knowledgeTitle()),
                    safe(match.evidenceText()), 0.5d, meta);
        }
        return new EvidenceItem(EvidenceItem.Kind.RELATION_EVIDENCE, match.knowledgeId(),
                match.paperId(), match.evidenceChunkId(), match.knowledgeId(), null,
                match.evidencePage(), safe(match.knowledgeTitle()), safe(match.evidenceText()),
                0.5d, Map.of("evidenceType", "", "reviewStatus", safe(match.reviewStatus())));
    }

    private Map<String, Object> relationMeta(Long sourceId, Long targetId, String sourceTitle,
                                             String targetTitle, String relationType, String label,
                                             String description, String judgmentType,
                                             String reviewStatus) {
        Map<String, Object> meta = new LinkedHashMap<>();
        if (sourceId != null) {
            meta.put("sourceId", sourceId);
        }
        if (targetId != null) {
            meta.put("targetId", targetId);
        }
        meta.put("sourceTitle", safe(sourceTitle));
        meta.put("targetTitle", safe(targetTitle));
        meta.put("relationType", safe(relationType));
        meta.put("label", safe(label));
        meta.put("description", safe(description));
        meta.put("judgmentType", safe(judgmentType));
        meta.put("reviewStatus", safe(reviewStatus));
        return meta;
    }

    private double confidence(BigDecimal value) {
        return value == null ? 0d : value.doubleValue();
    }

    private Map<String, Object> nodeView(GraphNodeResponse node) {
        return map("knowledgeId", node.id(), "title", safe(node.title()),
                "knowledgeType", safe(node.knowledgeType()), "confidence", node.confidence(),
                "sourceCount", node.sourceCount(), "degree", node.degree());
    }

    private Map<String, Object> edgeView(GraphEdgeResponse edge) {
        return map("relationId", edge.id(), "sourceId", edge.sourceId(),
                "targetId", edge.targetId(), "relationType", safe(edge.relationType()),
                "label", safe(edge.label()),
                "description", truncate(safe(edge.description()), MAX_DESCRIPTION_TEXT),
                "confidence", edge.confidence(), "judgmentType", safe(edge.judgmentType()),
                "paperId", edge.paperId(), "pageNumber", edge.evidencePage(),
                "chunkId", edge.evidenceChunkId(),
                "evidenceText", truncate(safe(edge.evidenceText()), MAX_EVIDENCE_TEXT));
    }

    private Map<String, Object> pathView(GraphPathResponse path) {
        return map("nodeIds", path.nodeIds(), "depth", path.depth(),
                "edges", path.edges().stream().map(this::pathEdgeView).toList());
    }

    private Map<String, Object> pathEdgeView(GraphPathEdgeResponse edge) {
        return map("relationId", edge.relationId(), "sourceId", edge.sourceId(),
                "targetId", edge.targetId(), "sourceTitle", safe(edge.sourceTitle()),
                "targetTitle", safe(edge.targetTitle()), "relationType", safe(edge.relationType()),
                "label", safe(edge.label()),
                "description", truncate(safe(edge.description()), MAX_DESCRIPTION_TEXT),
                "judgmentType", safe(edge.judgmentType()), "confidence", edge.confidence(),
                "paperId", edge.paperId(), "paperTitle", safe(edge.paperTitle()),
                "pageNumber", edge.evidencePage(),
                "evidenceText", truncate(safe(edge.evidenceText()), MAX_EVIDENCE_TEXT));
    }

    private Map<String, Object> relationView(KnowledgeRelationResponse relation) {
        return map("relationId", relation.id(), "projectId", relation.projectId(),
                "sourceKnowledgeId", relation.sourceKnowledgeId(),
                "targetKnowledgeId", relation.targetKnowledgeId(),
                "sourceTitle", safe(relation.sourceTitle()),
                "targetTitle", safe(relation.targetTitle()),
                "relationType", safe(relation.relationType()), "label", safe(relation.label()),
                "description", truncate(safe(relation.description()), MAX_DESCRIPTION_TEXT),
                "sourceType", safe(relation.sourceType()),
                "reviewStatus", safe(relation.reviewStatus()),
                "confidence", relation.confidence(), "paperId", relation.paperId(),
                "evidencePage", relation.evidencePage(), "evidenceChunkId", relation.evidenceChunkId(),
                "judgmentType", safe(relation.judgmentType()),
                "evidenceText", truncate(safe(relation.evidenceText()), MAX_EVIDENCE_TEXT));
    }

    private Map<String, Object> sourceView(KnowledgeSourceResponse source) {
        return map("paperId", source.paperId(), "chunkId", source.chunkId(),
                "pageNumber", source.pageNumber(), "section", safe(source.section()),
                "evidenceType", safe(source.evidenceType()),
                "evidenceText", truncate(safe(source.evidenceText()), MAX_EVIDENCE_TEXT),
                "confidence", source.confidence(), "reviewStatus", safe(source.reviewStatus()));
    }

    private Map<String, Object> crossPaperItemView(CrossPaperItemResponse paper) {
        return map("paperId", paper.paperId(), "title", safe(paper.title()),
                "publicationYear", paper.publicationYear(),
                "matches", paper.matches().stream().map(this::crossPaperMatchView).toList());
    }

    private Map<String, Object> crossPaperMatchView(CrossPaperMatchResponse match) {
        return map("knowledgeId", match.knowledgeId(), "knowledgeTitle", safe(match.knowledgeTitle()),
                "relationId", match.relationId(), "relationType", safe(match.relationType()),
                "direction", safe(match.relationDirection()), "judgmentType", safe(match.judgmentType()),
                "reviewStatus", safe(match.reviewStatus()), "pageNumber", match.evidencePage(),
                "chunkId", match.evidenceChunkId(),
                "evidenceText", truncate(safe(match.evidenceText()), MAX_EVIDENCE_TEXT));
    }

    private boolean containsIgnoreCase(String text, String keyword) {
        return text != null && keyword != null
                && text.toLowerCase(Locale.ROOT).contains(keyword.toLowerCase(Locale.ROOT));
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

    private double round(double value) {
        return Math.round(value * 10000d) / 10000d;
    }

    private Map<String, Object> map(Object... pairs) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (int index = 0; index + 1 < pairs.length; index += 2) {
            result.put(String.valueOf(pairs[index]), pairs[index + 1]);
        }
        return result;
    }
}
