package com.researchos.graph.repo.neo4j;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.graph.GraphExplorationService;
import com.researchos.graph.GraphPathFinder;
import com.researchos.graph.GraphQueryNormalizer;
import com.researchos.graph.GraphViewCatalog;
import com.researchos.graph.GraphViewStatsService;
import com.researchos.graph.GraphViewType;
import com.researchos.graph.KnowledgeGraphVersionService;
import com.researchos.graph.KnowledgeRelation;
import com.researchos.graph.dto.CrossPaperExploreResponse;
import com.researchos.graph.dto.GraphEdgeResponse;
import com.researchos.graph.dto.GraphNodeResponse;
import com.researchos.graph.dto.GraphPathExploreResponse;
import com.researchos.graph.dto.GraphQuery;
import com.researchos.graph.dto.GraphStatsResponse;
import com.researchos.graph.dto.KnowledgeGraphResponse;
import com.researchos.graph.mapper.KnowledgeRelationMapper;
import com.researchos.graph.neo4j.Neo4jClient;
import com.researchos.graph.repo.GraphRepository;
import com.researchos.knowledge.KnowledgeItem;
import com.researchos.knowledge.KnowledgeSource;
import com.researchos.knowledge.mapper.KnowledgeItemMapper;
import com.researchos.knowledge.mapper.KnowledgeSourceMapper;
import com.researchos.literature.Paper;
import com.researchos.project.ProjectAccessGuard;
import org.neo4j.driver.Record;
import org.neo4j.driver.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Neo4j 图查询实现：图结构与过滤由 Cypher 完成，证据正文、来源数、发布标记与统计回 MySQL 补全。
 *
 * <p>投影属性约定：所有业务 ID 以字符串存储，confidence 为 double，projectionVersion 为整数。
 * 仅当项目投影状态为 READY 且 provider 允许时才会被路由到本实现（P3/P4 接入状态路由）。</p>
 */
@Component
public class Neo4jGraphRepository implements GraphRepository {

    private static final int DEFAULT_GRAPH_LIMIT = 500;
    private static final int MAX_GRAPH_LIMIT = 2000;

    private final Neo4jClient neo4jClient;
    private final ProjectAccessGuard accessGuard;
    private final KnowledgeItemMapper itemMapper;
    private final KnowledgeSourceMapper sourceMapper;
    private final KnowledgeRelationMapper relationMapper;
    private final KnowledgeGraphVersionService versionService;
    private final GraphViewStatsService statsService;
    private final GraphExplorationService explorationService;

    public Neo4jGraphRepository(Neo4jClient neo4jClient, ProjectAccessGuard accessGuard,
                                KnowledgeItemMapper itemMapper, KnowledgeSourceMapper sourceMapper,
                                KnowledgeRelationMapper relationMapper,
                                KnowledgeGraphVersionService versionService,
                                GraphViewStatsService statsService,
                                GraphExplorationService explorationService) {
        this.neo4jClient = neo4jClient;
        this.accessGuard = accessGuard;
        this.itemMapper = itemMapper;
        this.sourceMapper = sourceMapper;
        this.relationMapper = relationMapper;
        this.versionService = versionService;
        this.statsService = statsService;
        this.explorationService = explorationService;
    }

    @Override
    public KnowledgeGraphResponse loadView(Long projectId, Long userId, String roleCode, GraphQuery query) {
        accessGuard.require(projectId, userId, roleCode);
        GraphViewType view = GraphQueryNormalizer.resolveView(query.view());
        String knowledgeTypeFilter = GraphQueryNormalizer.normalizeKnowledgeTypeFilter(query.knowledgeType());
        String relationTypeFilter = GraphQueryNormalizer.normalizeRelationTypeFilter(query.relationType());
        String reviewStatusFilter = GraphQueryNormalizer.normalizeReviewStatusFilter(query.reviewStatus());
        int depth = query.depth() == null ? 1 : Math.min(Math.max(query.depth(), 1), 2);
        int limit = query.limit() == null ? DEFAULT_GRAPH_LIMIT
                : Math.min(Math.max(query.limit(), 1), MAX_GRAPH_LIMIT);
        List<String> viewTypes = new ArrayList<>(GraphViewCatalog.knowledgeTypes(view));
        List<String> viewRelationTypes = new ArrayList<>(GraphViewCatalog.relationTypes(view));

        GraphViewQueryResult graph;
        if (query.nodeId() != null) {
            graph = loadNeighborhood(projectId, query.nodeId(), depth, limit, knowledgeTypeFilter,
                    relationTypeFilter, reviewStatusFilter, viewTypes, viewRelationTypes);
        } else if (relationTypeFilter != null) {
            graph = loadByRelationType(projectId, relationTypeFilter, limit, knowledgeTypeFilter,
                    reviewStatusFilter, viewTypes, viewRelationTypes);
        } else {
            graph = loadAll(projectId, limit, knowledgeTypeFilter, reviewStatusFilter,
                    viewTypes, viewRelationTypes);
        }
        return assembleViewResponse(projectId, view, graph);
    }

    @Override
    public GraphPathExploreResponse paths(Long projectId, Long userId, String roleCode,
                                          Long sourceId, Long targetId, Integer maxDepth, Integer maxPaths) {
        accessGuard.require(projectId, userId, roleCode);
        if (sourceId == null || targetId == null) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "请选择起点和终点实体");
        }
        if (sourceId.equals(targetId)) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "起点和终点不能是同一实体");
        }
        explorationService.requireKnowledgeInProject(sourceId, projectId);
        explorationService.requireKnowledgeInProject(targetId, projectId);
        int depth = clamp(maxDepth == null ? GraphPathFinder.DEFAULT_MAX_DEPTH : maxDepth,
                GraphPathFinder.MIN_MAX_DEPTH, GraphPathFinder.MAX_MAX_DEPTH);
        int pathLimit = clamp(maxPaths == null ? GraphPathFinder.DEFAULT_MAX_PATHS : maxPaths,
                1, GraphPathFinder.MAX_PATHS_LIMIT);

        Map<String, Object> params = new HashMap<>();
        params.put("projectId", String.valueOf(projectId));
        params.put("sourceId", String.valueOf(sourceId));
        params.put("targetId", String.valueOf(targetId));
        params.put("limit", pathLimit);
        String cypher = "MATCH (a:KnowledgeItem {projectId: $projectId, mysqlId: $sourceId, active: true}) "
                + "MATCH (b:KnowledgeItem {projectId: $projectId, mysqlId: $targetId, active: true}) "
                + "MATCH path = (a)-[rels:KNOWLEDGE_RELATION*1.." + depth + "]-(b) "
                + "WHERE all(r IN rels WHERE r.projectId = $projectId AND r.active = true "
                + "AND r.reviewStatus = 'APPROVED') "
                + "AND all(n IN nodes(path) WHERE n.projectId = $projectId AND n.active = true) "
                + "RETURN [n IN nodes(path) | n.mysqlId] AS nodeIds, "
                + "[r IN relationships(path) | r.relationId] AS relationIds "
                + "LIMIT $limit";
        List<Record> records = neo4jClient.query(cypher, params);
        List<List<Long>> nodeIdLists = new ArrayList<>();
        List<List<Long>> relationIdLists = new ArrayList<>();
        Set<Long> allRelationIds = new LinkedHashSet<>();
        for (Record record : records) {
            List<Long> nodeIds = longList(record.get("nodeIds"));
            List<Long> relationIds = longList(record.get("relationIds"));
            if (nodeIds.size() < 2 || relationIds.size() != nodeIds.size() - 1) {
                continue;
            }
            if (new HashSet<>(nodeIds).size() != nodeIds.size()) {
                continue;
            }
            if (!nodeIds.get(0).equals(sourceId)) {
                Collections.reverse(nodeIds);
                Collections.reverse(relationIds);
            }
            if (!nodeIds.get(0).equals(sourceId) || !nodeIds.get(nodeIds.size() - 1).equals(targetId)) {
                continue;
            }
            nodeIdLists.add(nodeIds);
            relationIdLists.add(relationIds);
            allRelationIds.addAll(relationIds);
            if (nodeIdLists.size() >= pathLimit) {
                break;
            }
        }
        Map<Long, KnowledgeRelation> relationMap = new HashMap<>();
        if (!allRelationIds.isEmpty()) {
            relationMapper.selectBatchIds(allRelationIds).stream()
                    .filter(relation -> relation.getDeleted() == null || relation.getDeleted() == 0L)
                    .forEach(relation -> relationMap.put(relation.getId(), relation));
        }
        List<GraphPathFinder.Path> paths = new ArrayList<>();
        for (int index = 0; index < nodeIdLists.size(); index++) {
            List<KnowledgeRelation> edges = new ArrayList<>();
            boolean complete = true;
            for (Long relationId : relationIdLists.get(index)) {
                KnowledgeRelation relation = relationMap.get(relationId);
                if (relation == null) {
                    complete = false;
                    break;
                }
                edges.add(relation);
            }
            if (complete) {
                paths.add(new GraphPathFinder.Path(nodeIdLists.get(index), edges));
            }
        }
        boolean truncated = paths.size() >= pathLimit;
        Map<Long, KnowledgeItem> itemMap = explorationService.itemsById(projectId);
        Map<Long, Paper> papers = explorationService.projectPapers(projectId);
        return explorationService.assemblePaths(sourceId, targetId, depth,
                new GraphPathFinder.Result(paths, truncated), itemMap, papers);
    }

    @Override
    public CrossPaperExploreResponse crossPaper(Long projectId, Long userId, String roleCode, Long knowledgeId) {
        accessGuard.require(projectId, userId, roleCode);
        KnowledgeItem focal = explorationService.requireKnowledgeInProject(knowledgeId, projectId);
        Map<Long, KnowledgeItem> itemMap = explorationService.itemsById(projectId);

        Map<String, Object> params = new HashMap<>();
        params.put("projectId", String.valueOf(projectId));
        params.put("knowledgeId", String.valueOf(knowledgeId));
        String cypher = "MATCH (n:KnowledgeItem {projectId: $projectId, mysqlId: $knowledgeId, active: true}) "
                + "MATCH (n)-[r:KNOWLEDGE_RELATION]-(m:KnowledgeItem) "
                + "WHERE r.projectId = $projectId AND r.active = true AND r.reviewStatus = 'APPROVED' "
                + "AND m.projectId = $projectId AND m.active = true "
                + "RETURN DISTINCT r.relationId AS relationId";
        List<Long> relationIds = new ArrayList<>();
        for (Record record : neo4jClient.query(cypher, params)) {
            Long relationId = longValue(record.get("relationId"));
            if (relationId != null) {
                relationIds.add(relationId);
            }
        }
        List<KnowledgeRelation> relations = new ArrayList<>();
        if (!relationIds.isEmpty()) {
            relationMapper.selectBatchIds(relationIds).stream()
                    .filter(relation -> relation.getDeleted() == null || relation.getDeleted() == 0L)
                    .filter(relation -> projectId.equals(relation.getProjectId()))
                    .filter(relation -> "APPROVED".equals(relation.getReviewStatus()))
                    .filter(relation -> itemMap.containsKey(relation.getSourceKnowledgeId())
                            && itemMap.containsKey(relation.getTargetKnowledgeId()))
                    .forEach(relations::add);
        }
        return explorationService.buildCrossPaper(projectId, focal, itemMap, relations);
    }

    private GraphViewQueryResult loadAll(Long projectId, int limit, String knowledgeTypeFilter,
                                         String reviewStatusFilter, List<String> viewTypes,
                                         List<String> viewRelationTypes) {
        Map<String, Object> params = new HashMap<>();
        params.put("projectId", String.valueOf(projectId));
        params.put("viewTypes", viewTypes);
        if (knowledgeTypeFilter != null) {
            params.put("knowledgeType", knowledgeTypeFilter);
        }
        if (reviewStatusFilter != null) {
            params.put("reviewStatus", reviewStatusFilter);
        }
        params.put("limit", limit + 1);
        String nodeCypher = "MATCH (n:KnowledgeItem) WHERE "
                + nodeWhere("n", knowledgeTypeFilter, reviewStatusFilter)
                + " RETURN n.mysqlId AS mysqlId, n.title AS title, n.knowledgeType AS knowledgeType, "
                + "n.reviewStatus AS reviewStatus, n.confidence AS confidence "
                + "ORDER BY toInteger(n.mysqlId) DESC LIMIT $limit";
        List<NodeRow> rows = mapNodes(neo4jClient.query(nodeCypher, params));
        boolean truncated = rows.size() > limit;
        List<NodeRow> nodes = truncated ? new ArrayList<>(rows.subList(0, limit)) : rows;
        List<EdgeRow> edges = queryEdgesBetween(projectId, nodeIds(nodes), viewRelationTypes, null);
        return new GraphViewQueryResult(nodes, edges, truncated);
    }

    private GraphViewQueryResult loadByRelationType(Long projectId, String relationTypeFilter, int limit,
                                                    String knowledgeTypeFilter, String reviewStatusFilter,
                                                    List<String> viewTypes, List<String> viewRelationTypes) {
        Map<String, Object> params = new HashMap<>();
        params.put("projectId", String.valueOf(projectId));
        params.put("viewTypes", viewTypes);
        params.put("viewRelationTypes", viewRelationTypes);
        params.put("relationType", relationTypeFilter);
        if (knowledgeTypeFilter != null) {
            params.put("knowledgeType", knowledgeTypeFilter);
        }
        if (reviewStatusFilter != null) {
            params.put("reviewStatus", reviewStatusFilter);
        }
        String edgeCypher = "MATCH (a:KnowledgeItem)-[r:KNOWLEDGE_RELATION]->(b:KnowledgeItem) WHERE "
                + nodeWhere("a", knowledgeTypeFilter, reviewStatusFilter)
                + " AND " + nodeWhere("b", knowledgeTypeFilter, reviewStatusFilter)
                + " AND r.projectId = $projectId AND r.active = true AND r.reviewStatus = 'APPROVED' "
                + "AND r.relationType IN $viewRelationTypes AND r.relationType = $relationType "
                + "RETURN r.relationId AS relationId, a.mysqlId AS sourceId, b.mysqlId AS targetId, "
                + "r.relationType AS relationType, r.label AS label, r.description AS description, "
                + "r.confidence AS confidence, r.judgmentType AS judgmentType, r.reviewStatus AS reviewStatus, "
                + "r.paperId AS paperId, r.evidencePage AS evidencePage, r.evidenceChunkId AS evidenceChunkId "
                + "ORDER BY toInteger(r.relationId) ASC";
        List<EdgeRow> allEdges = mapEdges(neo4jClient.query(edgeCypher, params));
        Set<String> endpointIds = new LinkedHashSet<>();
        for (EdgeRow edge : allEdges) {
            endpointIds.add(edge.sourceId());
            endpointIds.add(edge.targetId());
        }
        if (endpointIds.isEmpty()) {
            return new GraphViewQueryResult(List.of(), List.of(), false);
        }
        params.put("endpointIds", new ArrayList<>(endpointIds));
        params.put("limit", limit + 1);
        String nodeCypher = "MATCH (n:KnowledgeItem) WHERE "
                + nodeWhere("n", knowledgeTypeFilter, reviewStatusFilter)
                + " AND n.mysqlId IN $endpointIds "
                + "RETURN n.mysqlId AS mysqlId, n.title AS title, n.knowledgeType AS knowledgeType, "
                + "n.reviewStatus AS reviewStatus, n.confidence AS confidence "
                + "ORDER BY toInteger(n.mysqlId) DESC LIMIT $limit";
        List<NodeRow> rows = mapNodes(neo4jClient.query(nodeCypher, params));
        boolean truncated = rows.size() > limit;
        List<NodeRow> nodes = truncated ? new ArrayList<>(rows.subList(0, limit)) : rows;
        Set<String> finalIds = new HashSet<>(nodeIds(nodes));
        List<EdgeRow> edges = allEdges.stream()
                .filter(edge -> finalIds.contains(edge.sourceId()) && finalIds.contains(edge.targetId()))
                .toList();
        return new GraphViewQueryResult(nodes, edges, truncated);
    }

    private GraphViewQueryResult loadNeighborhood(Long projectId, Long centerId, int depth, int limit,
                                                  String knowledgeTypeFilter, String relationTypeFilter,
                                                  String reviewStatusFilter, List<String> viewTypes,
                                                  List<String> viewRelationTypes) {
        Map<String, Object> params = new HashMap<>();
        params.put("projectId", String.valueOf(projectId));
        params.put("centerId", String.valueOf(centerId));
        params.put("viewTypes", viewTypes);
        params.put("viewRelationTypes", viewRelationTypes);
        if (knowledgeTypeFilter != null) {
            params.put("knowledgeType", knowledgeTypeFilter);
        }
        if (relationTypeFilter != null) {
            params.put("relationType", relationTypeFilter);
        }
        if (reviewStatusFilter != null) {
            params.put("reviewStatus", reviewStatusFilter);
        }
        String centerCypher = "MATCH (c:KnowledgeItem) WHERE c.mysqlId = $centerId AND "
                + nodeWhere("c", knowledgeTypeFilter, reviewStatusFilter)
                + " RETURN c.mysqlId AS mysqlId, c.title AS title, c.knowledgeType AS knowledgeType, "
                + "c.reviewStatus AS reviewStatus, c.confidence AS confidence LIMIT 1";
        List<NodeRow> centerRows = mapNodes(neo4jClient.query(centerCypher, params));
        if (centerRows.isEmpty()) {
            return new GraphViewQueryResult(List.of(), List.of(), false);
        }
        NodeRow center = centerRows.get(0);
        if (relationTypeFilter != null) {
            String endpointCheck = "MATCH (c:KnowledgeItem)-[r:KNOWLEDGE_RELATION]-(o:KnowledgeItem) "
                    + "WHERE c.mysqlId = $centerId AND c.projectId = $projectId AND c.active = true "
                    + "AND o.projectId = $projectId AND o.active = true "
                    + "AND r.projectId = $projectId AND r.active = true AND r.reviewStatus = 'APPROVED' "
                    + "AND r.relationType IN $viewRelationTypes AND r.relationType = $relationType "
                    + "AND " + nodeWhere("o", knowledgeTypeFilter, reviewStatusFilter)
                    + " RETURN count(r) AS cnt LIMIT 1";
            List<Record> check = neo4jClient.query(endpointCheck, params);
            if (check.isEmpty() || check.get(0).get("cnt").asLong() == 0L) {
                return new GraphViewQueryResult(List.of(), List.of(), false);
            }
        }
        String relationFilter = "r.projectId = $projectId AND r.active = true "
                + "AND r.reviewStatus = 'APPROVED' AND r.relationType IN $viewRelationTypes "
                + (relationTypeFilter != null ? "AND r.relationType = $relationType " : "");
        String pathNodeFilter = "n.projectId = $projectId AND n.active = true AND n.knowledgeType IN $viewTypes "
                + (knowledgeTypeFilter != null ? "AND n.knowledgeType = $knowledgeType " : "")
                + (reviewStatusFilter != null ? "AND n.reviewStatus = $reviewStatus " : "");
        String bfsCypher = "MATCH (c:KnowledgeItem {projectId: $projectId, mysqlId: $centerId, active: true}) "
                + "MATCH path = (c)-[rels:KNOWLEDGE_RELATION*1.." + depth + "]-(m:KnowledgeItem) "
                + "WHERE all(r IN rels WHERE " + relationFilter + ") "
                + "AND all(n IN nodes(path) WHERE " + pathNodeFilter + ") "
                + "RETURN DISTINCT m.mysqlId AS mysqlId, m.title AS title, m.knowledgeType AS knowledgeType, "
                + "m.reviewStatus AS reviewStatus, m.confidence AS confidence "
                + "ORDER BY toInteger(m.mysqlId) DESC LIMIT $limit";
        params.put("limit", limit + 1);
        List<NodeRow> reachableRows = mapNodes(neo4jClient.query(bfsCypher, params));
        Map<String, NodeRow> merged = new LinkedHashMap<>();
        merged.put(center.mysqlId(), center);
        for (NodeRow row : reachableRows) {
            merged.putIfAbsent(row.mysqlId(), row);
        }
        List<NodeRow> mergedNodes = new ArrayList<>(merged.values());
        mergedNodes.sort((left, right) -> Long.compare(
                Long.parseLong(right.mysqlId()), Long.parseLong(left.mysqlId())));
        boolean truncated = mergedNodes.size() > limit;
        List<NodeRow> nodes = truncated ? new ArrayList<>(mergedNodes.subList(0, limit)) : mergedNodes;
        List<EdgeRow> edges = queryEdgesBetween(projectId, nodeIds(nodes), viewRelationTypes, relationTypeFilter);
        return new GraphViewQueryResult(nodes, edges, truncated);
    }

    private List<EdgeRow> queryEdgesBetween(Long projectId, List<String> nodeIds,
                                            List<String> viewRelationTypes, String relationTypeFilter) {
        if (nodeIds.isEmpty()) {
            return List.of();
        }
        Map<String, Object> params = new HashMap<>();
        params.put("projectId", String.valueOf(projectId));
        params.put("viewRelationTypes", viewRelationTypes);
        params.put("nodeIds", nodeIds);
        if (relationTypeFilter != null) {
            params.put("relationType", relationTypeFilter);
        }
        String cypher = "MATCH (a:KnowledgeItem)-[r:KNOWLEDGE_RELATION]->(b:KnowledgeItem) "
                + "WHERE a.projectId = $projectId AND b.projectId = $projectId "
                + "AND a.active = true AND b.active = true "
                + "AND r.projectId = $projectId AND r.active = true AND r.reviewStatus = 'APPROVED' "
                + "AND r.relationType IN $viewRelationTypes "
                + (relationTypeFilter != null ? "AND r.relationType = $relationType " : "")
                + "AND a.mysqlId IN $nodeIds AND b.mysqlId IN $nodeIds "
                + "RETURN r.relationId AS relationId, a.mysqlId AS sourceId, b.mysqlId AS targetId, "
                + "r.relationType AS relationType, r.label AS label, r.description AS description, "
                + "r.confidence AS confidence, r.judgmentType AS judgmentType, r.reviewStatus AS reviewStatus, "
                + "r.paperId AS paperId, r.evidencePage AS evidencePage, r.evidenceChunkId AS evidenceChunkId "
                + "ORDER BY toInteger(r.relationId) ASC";
        return mapEdges(neo4jClient.query(cypher, params));
    }

    private KnowledgeGraphResponse assembleViewResponse(Long projectId, GraphViewType view,
                                                        GraphViewQueryResult graph) {
        Map<String, Long> sourceCounts = countSources(graph.nodes());
        Map<String, Integer> degrees = new HashMap<>();
        for (EdgeRow edge : graph.edges()) {
            degrees.merge(edge.sourceId(), 1, Integer::sum);
            degrees.merge(edge.targetId(), 1, Integer::sum);
        }
        KnowledgeGraphVersionService.PublishedMembership published =
                versionService.publishedMembership(projectId);
        Set<Long> publishedNodeIds = published == null ? Set.of() : published.nodeIds();
        Set<String> publishedEdgeKeys = published == null ? Set.of() : published.edgeKeys();
        Map<Long, KnowledgeRelation> relationDetails = loadRelationDetails(graph.edges());

        List<GraphNodeResponse> nodes = graph.nodes().stream()
                .map(row -> {
                    Long id = Long.parseLong(row.mysqlId());
                    return new GraphNodeResponse(id, row.title(), row.knowledgeType(), row.reviewStatus(),
                            row.confidence(), sourceCounts.getOrDefault(row.mysqlId(), 0L).intValue(),
                            degrees.getOrDefault(row.mysqlId(), 0),
                            publishedNodeIds.contains(id));
                })
                .toList();
        List<GraphEdgeResponse> edges = graph.edges().stream()
                .map(edge -> toEdgeResponse(edge, relationDetails, publishedEdgeKeys))
                .toList();

        List<KnowledgeItem> allItems = itemMapper.selectList(new LambdaQueryWrapper<KnowledgeItem>()
                .eq(KnowledgeItem::getProjectId, projectId)
                .eq(KnowledgeItem::getDeleted, 0L)
                .orderByDesc(KnowledgeItem::getId));
        List<KnowledgeRelation> allRelations = relationMapper.selectList(new LambdaQueryWrapper<KnowledgeRelation>()
                .eq(KnowledgeRelation::getProjectId, projectId)
                .eq(KnowledgeRelation::getDeleted, 0L)
                .orderByAsc(KnowledgeRelation::getId));
        GraphStatsResponse stats = buildStats(allItems, allRelations);
        Map<String, Long> viewStats = statsService.stats(view, allItems, allRelations);
        return new KnowledgeGraphResponse(nodes, edges, stats, view.name().toLowerCase(Locale.ROOT),
                viewStats, graph.truncated());
    }

    private GraphStatsResponse buildStats(List<KnowledgeItem> allItems, List<KnowledgeRelation> allRelations) {
        long approvedNodes = allItems.stream()
                .filter(item -> "APPROVED".equals(item.getReviewStatus())).count();
        Set<Long> allItemIds = allItems.stream().map(KnowledgeItem::getId).collect(Collectors.toSet());
        long approvedEdges = allRelations.stream()
                .filter(relation -> "APPROVED".equals(relation.getReviewStatus()))
                .filter(relation -> allItemIds.contains(relation.getSourceKnowledgeId())
                        && allItemIds.contains(relation.getTargetKnowledgeId()))
                .count();
        long pendingEdges = allRelations.stream()
                .filter(relation -> "PENDING".equals(relation.getReviewStatus()))
                .filter(relation -> allItemIds.contains(relation.getSourceKnowledgeId())
                        && allItemIds.contains(relation.getTargetKnowledgeId()))
                .count();
        return new GraphStatsResponse(allItems.size(), (int) approvedNodes,
                allItems.size() - (int) approvedNodes, (int) approvedEdges, (int) pendingEdges);
    }

    private Map<String, Long> countSources(List<NodeRow> nodes) {
        if (nodes.isEmpty()) {
            return Map.of();
        }
        List<Long> ids = nodes.stream().map(row -> Long.parseLong(row.mysqlId())).toList();
        Map<String, Long> counts = new HashMap<>();
        sourceMapper.selectList(new LambdaQueryWrapper<KnowledgeSource>()
                        .in(KnowledgeSource::getKnowledgeId, ids)
                        .eq(KnowledgeSource::getDeleted, 0L))
                .forEach(source -> counts.merge(String.valueOf(source.getKnowledgeId()), 1L, Long::sum));
        return counts;
    }

    private Map<Long, KnowledgeRelation> loadRelationDetails(List<EdgeRow> edges) {
        if (edges.isEmpty()) {
            return Map.of();
        }
        List<Long> ids = edges.stream().map(edge -> Long.parseLong(edge.relationId())).distinct().toList();
        Map<Long, KnowledgeRelation> map = new HashMap<>();
        relationMapper.selectBatchIds(ids).forEach(relation -> map.put(relation.getId(), relation));
        return map;
    }

    private GraphEdgeResponse toEdgeResponse(EdgeRow edge, Map<Long, KnowledgeRelation> relationDetails,
                                             Set<String> publishedEdgeKeys) {
        Long relationId = Long.parseLong(edge.relationId());
        Long sourceId = Long.parseLong(edge.sourceId());
        Long targetId = Long.parseLong(edge.targetId());
        KnowledgeRelation detail = relationDetails.get(relationId);
        String sourceType = detail == null ? null : detail.getSourceType();
        String evidenceText = detail == null ? null : detail.getEvidenceText();
        boolean published = publishedEdgeKeys.contains(
                KnowledgeGraphVersionService.edgeKey(sourceId, targetId, edge.relationType()));
        return new GraphEdgeResponse(relationId, sourceId, targetId, edge.relationType(), edge.label(),
                sourceType, edge.reviewStatus(), edge.confidence(), edge.description(),
                edge.paperId(), evidenceText, edge.evidencePage(), edge.evidenceChunkId(),
                edge.judgmentType(), published);
    }

    private String nodeWhere(String alias, String knowledgeTypeFilter, String reviewStatusFilter) {
        StringBuilder where = new StringBuilder(alias + ".projectId = $projectId AND " + alias
                + ".active = true AND " + alias + ".knowledgeType IN $viewTypes");
        if (knowledgeTypeFilter != null) {
            where.append(" AND ").append(alias).append(".knowledgeType = $knowledgeType");
        }
        if (reviewStatusFilter != null) {
            where.append(" AND ").append(alias).append(".reviewStatus = $reviewStatus");
        }
        return where.toString();
    }

    private List<String> nodeIds(List<NodeRow> nodes) {
        return nodes.stream().map(NodeRow::mysqlId).toList();
    }

    private List<NodeRow> mapNodes(List<Record> records) {
        List<NodeRow> rows = new ArrayList<>();
        for (Record record : records) {
            String mysqlId = text(record.get("mysqlId"));
            if (mysqlId == null) {
                continue;
            }
            rows.add(new NodeRow(mysqlId, text(record.get("title")), text(record.get("knowledgeType")),
                    text(record.get("reviewStatus")), decimal(record.get("confidence"))));
        }
        return rows;
    }

    private List<EdgeRow> mapEdges(List<Record> records) {
        List<EdgeRow> rows = new ArrayList<>();
        for (Record record : records) {
            String relationId = text(record.get("relationId"));
            if (relationId == null) {
                continue;
            }
            rows.add(new EdgeRow(relationId, text(record.get("sourceId")), text(record.get("targetId")),
                    text(record.get("relationType")), text(record.get("label")), text(record.get("description")),
                    decimal(record.get("confidence")), text(record.get("judgmentType")),
                    text(record.get("reviewStatus")), longValue(record.get("paperId")),
                    intValue(record.get("evidencePage")), longValue(record.get("evidenceChunkId"))));
        }
        return rows;
    }

    private static String text(Value value) {
        if (value == null || value.isNull()) {
            return null;
        }
        Object raw = value.asObject();
        return raw == null ? null : String.valueOf(raw);
    }

    private static Long longValue(Value value) {
        if (value == null || value.isNull()) {
            return null;
        }
        Object raw = value.asObject();
        if (raw instanceof Number number) {
            return number.longValue();
        }
        try {
            return Long.parseLong(String.valueOf(raw).trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static Integer intValue(Value value) {
        Long parsed = longValue(value);
        return parsed == null ? null : parsed.intValue();
    }

    private static BigDecimal decimal(Value value) {
        if (value == null || value.isNull()) {
            return null;
        }
        Object raw = value.asObject();
        if (raw instanceof BigDecimal decimal) {
            return decimal;
        }
        if (raw instanceof Number number) {
            return BigDecimal.valueOf(number.doubleValue()).setScale(3, RoundingMode.HALF_UP);
        }
        try {
            return new BigDecimal(String.valueOf(raw));
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static List<Long> longList(Value value) {
        List<Long> result = new ArrayList<>();
        if (value == null || value.isNull()) {
            return result;
        }
        for (Object item : value.asList()) {
            if (item == null) {
                continue;
            }
            if (item instanceof Number number) {
                result.add(number.longValue());
                continue;
            }
            try {
                result.add(Long.parseLong(String.valueOf(item).trim()));
            } catch (NumberFormatException ignored) {
                // 非法 ID 跳过，保持路径组装健壮
            }
        }
        return result;
    }

    private static int clamp(int value, int min, int max) {
        return Math.min(Math.max(value, min), max);
    }

    private record NodeRow(String mysqlId, String title, String knowledgeType, String reviewStatus,
                           BigDecimal confidence) {
    }

    private record EdgeRow(String relationId, String sourceId, String targetId, String relationType,
                           String label, String description, BigDecimal confidence, String judgmentType,
                           String reviewStatus, Long paperId, Integer evidencePage, Long evidenceChunkId) {
    }

    private record GraphViewQueryResult(List<NodeRow> nodes, List<EdgeRow> edges, boolean truncated) {
    }
}
