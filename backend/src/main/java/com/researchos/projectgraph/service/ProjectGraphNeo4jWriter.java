package com.researchos.projectgraph.service;

import com.researchos.graph.neo4j.Neo4jClient;
import org.neo4j.driver.Record;
import org.neo4j.driver.Session;
import org.neo4j.driver.Value;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 项目图谱 Neo4j 版本子图读写：以独立标签 + graphId/versionId 属性隔离每个版本，
 * 构建/发布只操作当前 versionId 子图，查询按 versionId 过滤。
 */
@Component
public class ProjectGraphNeo4jWriter {

    private static final Logger log = LoggerFactory.getLogger(ProjectGraphNeo4jWriter.class);
    private static final String CLEAR_VERSION =
            "MATCH (n:ProjectGraphNode {versionId: $versionId}) DETACH DELETE n";
    private static final String CREATE_NODE =
            "CREATE (n:ProjectGraphNode {mysqlId: $mysqlId, graphId: $graphId, versionId: $versionId, "
                    + "projectId: $projectId, name: $name, nodeType: $nodeType, reviewStatus: $reviewStatus})";
    private static final String CREATE_RELATION =
            "MATCH (a:ProjectGraphNode {versionId: $versionId, mysqlId: $sourceId}) "
                    + "MATCH (b:ProjectGraphNode {versionId: $versionId, mysqlId: $targetId}) "
                    + "CREATE (a)-[r:PROJECT_GRAPH_REL {mysqlId: $mysqlId, graphId: $graphId, "
                    + "versionId: $versionId, projectId: $projectId, relationType: $relationType, "
                    + "relationCategory: $relationCategory, sourceType: $sourceType, "
                    + "confidence: $confidence}]->(b)";
    private static final String COUNT_NODES =
            "MATCH (n:ProjectGraphNode {versionId: $versionId}) RETURN count(n) AS cnt";
    private static final String COUNT_RELATIONS =
            "MATCH ()-[r:PROJECT_GRAPH_REL {versionId: $versionId}]->() RETURN count(r) AS cnt";
    private static final String LOAD_NODES =
            "MATCH (n:ProjectGraphNode {versionId: $versionId}) RETURN n.mysqlId AS mysqlId, "
                    + "n.name AS name, n.nodeType AS nodeType, n.reviewStatus AS reviewStatus, "
                    + "n.graphId AS graphId, n.projectId AS projectId";
    private static final String LOAD_RELATIONS =
            "MATCH (a:ProjectGraphNode {versionId: $versionId})-[r:PROJECT_GRAPH_REL {versionId: $versionId}]->(b) "
                    + "RETURN r.mysqlId AS mysqlId, a.mysqlId AS sourceId, b.mysqlId AS targetId, "
                    + "r.relationType AS relationType, r.relationCategory AS relationCategory, "
                    + "r.sourceType AS sourceType, r.confidence AS confidence, r.graphId AS graphId, "
                    + "r.projectId AS projectId";

    private final Neo4jClient neo4jClient;

    public ProjectGraphNeo4jWriter(Neo4jClient neo4jClient) {
        this.neo4jClient = neo4jClient;
    }

    public boolean isAvailable() {
        return neo4jClient.isEnabled();
    }

    /** 重建某个版本子图；Neo4j 未启用时返回 false，启用但失败抛异常。 */
    public boolean replaceVersionSubgraph(Long versionId, Long graphId, Long projectId,
                                          List<Map<String, Object>> nodes,
                                          List<Map<String, Object>> relations) {
        if (!neo4jClient.isEnabled()) {
            return false;
        }
        try (Session session = neo4jClient.openSession()) {
            session.executeWrite(tx -> {
                tx.run(CLEAR_VERSION, Map.of("versionId", versionId)).consume();
                for (Map<String, Object> node : nodes) {
                    Map<String, Object> params = new HashMap<>(node);
                    params.put("versionId", versionId);
                    params.put("graphId", graphId);
                    params.put("projectId", projectId);
                    tx.run(CREATE_NODE, params).consume();
                }
                for (Map<String, Object> relation : relations) {
                    Map<String, Object> params = new HashMap<>(relation);
                    params.put("versionId", versionId);
                    params.put("graphId", graphId);
                    params.put("projectId", projectId);
                    tx.run(CREATE_RELATION, params).consume();
                }
                return null;
            });
            return true;
        }
    }

    public void deleteVersionSubgraph(Long versionId) {
        if (!neo4jClient.isEnabled()) {
            return;
        }
        try (Session session = neo4jClient.openSession()) {
            session.executeWrite(tx -> {
                tx.run(CLEAR_VERSION, Map.of("versionId", versionId)).consume();
                return null;
            });
        } catch (RuntimeException ex) {
            log.warn("清理项目图谱版本子图失败 versionId={}: {}", versionId, ex.getMessage());
        }
    }

    public long[] countVersion(Long versionId) {
        if (!neo4jClient.isEnabled()) {
            return new long[]{-1, -1};
        }
        try {
            List<Record> nodeRows = neo4jClient.query(COUNT_NODES, Map.of("versionId", versionId));
            List<Record> relRows = neo4jClient.query(COUNT_RELATIONS, Map.of("versionId", versionId));
            long nodes = nodeRows.isEmpty() ? 0 : nodeRows.get(0).get("cnt").asLong();
            long relations = relRows.isEmpty() ? 0 : relRows.get(0).get("cnt").asLong();
            return new long[]{nodes, relations};
        } catch (RuntimeException ex) {
            log.warn("统计项目图谱版本子图失败 versionId={}: {}", versionId, ex.getMessage());
            return new long[]{-1, -1};
        }
    }

    public boolean verifyCounts(Long versionId, int expectedNodes, int expectedRelations) {
        long[] counts = countVersion(versionId);
        return counts[0] == expectedNodes && counts[1] == expectedRelations;
    }

    /** 读取版本子图；Neo4j 未启用或失败返回 null（调用方降级 MySQL）。 */
    public VersionGraph loadVersionGraph(Long versionId) {
        if (!neo4jClient.isEnabled()) {
            return null;
        }
        try {
            List<Map<String, Object>> nodes = new ArrayList<>();
            for (Record row : neo4jClient.query(LOAD_NODES, Map.of("versionId", versionId))) {
                Map<String, Object> map = new LinkedHashMap<>();
                map.put("mysqlId", row.get("mysqlId").asLong());
                map.put("name", row.get("name").isNull() ? null : row.get("name").asString());
                map.put("nodeType", row.get("nodeType").isNull() ? null : row.get("nodeType").asString());
                map.put("reviewStatus", row.get("reviewStatus").isNull() ? null : row.get("reviewStatus").asString());
                map.put("graphId", row.get("graphId").isNull() ? null : row.get("graphId").asLong());
                map.put("projectId", row.get("projectId").isNull() ? null : row.get("projectId").asLong());
                nodes.add(map);
            }
            List<Map<String, Object>> relations = new ArrayList<>();
            for (Record row : neo4jClient.query(LOAD_RELATIONS, Map.of("versionId", versionId))) {
                Map<String, Object> map = new LinkedHashMap<>();
                map.put("mysqlId", row.get("mysqlId").asLong());
                map.put("sourceId", row.get("sourceId").asLong());
                map.put("targetId", row.get("targetId").asLong());
                map.put("relationType", row.get("relationType").isNull() ? null : row.get("relationType").asString());
                map.put("relationCategory", row.get("relationCategory").isNull() ? null : row.get("relationCategory").asString());
                map.put("sourceType", row.get("sourceType").isNull() ? null : row.get("sourceType").asString());
                Value confidence = row.get("confidence");
                map.put("confidence", confidence == null || confidence.isNull() ? null : confidence.asDouble());
                relations.add(map);
            }
            return new VersionGraph(nodes, relations);
        } catch (RuntimeException ex) {
            log.warn("读取项目图谱版本子图失败，降级 MySQL versionId={}: {}", versionId, ex.getMessage());
            return null;
        }
    }

    public record VersionGraph(List<Map<String, Object>> nodes, List<Map<String, Object>> relations) {
    }
}
