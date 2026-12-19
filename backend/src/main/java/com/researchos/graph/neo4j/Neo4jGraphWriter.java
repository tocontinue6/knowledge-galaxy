package com.researchos.graph.neo4j;

import com.researchos.common.util.JsonUtils;
import com.researchos.graph.KnowledgeRelation;
import com.researchos.graph.projection.EndpointMissingException;
import com.researchos.graph.projection.GraphOutboxEvent;
import com.researchos.knowledge.KnowledgeItem;
import org.neo4j.driver.Record;
import org.neo4j.driver.Result;
import org.neo4j.driver.Session;
import org.neo4j.driver.TransactionContext;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Neo4j 图谱写入器：事件消费、全量回填与对账修复的统一 Cypher 出口。
 *
 * <p>所有 upsert/delete 都带 projectionVersion 版本保护：只有 incomingVersion 大于已存版本才覆盖；
 * 删除采用墓碑语义（active=false），旧 upsert 不能复活已删除对象。
 * 一个批次的事件在同一事务内按序执行，保证关系端点先于关系存在。</p>
 */
@Component
public class Neo4jGraphWriter {

    private static final int SUMMARY_MAX_LENGTH = 500;

    private static final String NODE_UPSERT = "MERGE (n:KnowledgeItem {projectId: $projectId, mysqlId: $mysqlId}) "
            + "ON CREATE SET n.projectionVersion = -1 "
            + "WITH n WHERE n.projectionVersion < $projectionVersion "
            + "SET n.knowledgeType = $knowledgeType, n.title = $title, n.alias = $alias, "
            + "    n.reviewStatus = $reviewStatus, n.confidence = $confidence, n.summary = $summary, "
            + "    n.active = $active, n.projectionVersion = $projectionVersion, n.updatedAt = $updatedAt";

    private static final String NODE_DELETE = "MERGE (n:KnowledgeItem {projectId: $projectId, mysqlId: $mysqlId}) "
            + "ON CREATE SET n.projectionVersion = -1 "
            + "WITH n WHERE n.projectionVersion < $projectionVersion "
            + "SET n.active = false, n.projectionVersion = $projectionVersion, n.updatedAt = $updatedAt";

    private static final String NODE_DISABLE_RELATIONS = "MATCH (n:KnowledgeItem {projectId: $projectId, mysqlId: $mysqlId})"
            + "-[r:KNOWLEDGE_RELATION]-(:KnowledgeItem) "
            + "WHERE r.projectId = $projectId AND r.active = true "
            + "SET r.active = false, r.updatedAt = $updatedAt";

    private static final String RELATION_UPSERT = "MATCH (a:KnowledgeItem {projectId: $projectId, mysqlId: $sourceId, active: true}) "
            + "MATCH (b:KnowledgeItem {projectId: $projectId, mysqlId: $targetId, active: true}) "
            + "MERGE (a)-[r:KNOWLEDGE_RELATION {projectId: $projectId, relationId: $relationId}]->(b) "
            + "ON CREATE SET r.projectionVersion = -1 "
            + "WITH r WHERE r.projectionVersion < $projectionVersion "
            + "SET r.sourceId = $sourceId, r.targetId = $targetId, r.relationType = $relationType, "
            + "    r.label = $label, r.description = $description, r.confidence = $confidence, "
            + "    r.judgmentType = $judgmentType, r.reviewStatus = $reviewStatus, r.paperId = $paperId, "
            + "    r.evidencePage = $evidencePage, r.evidenceChunkId = $evidenceChunkId, "
            + "    r.active = $active, r.projectionVersion = $projectionVersion, r.updatedAt = $updatedAt "
            + "RETURN count(r) AS applied";

    private static final String RELATION_ENDPOINT_CHECK = "OPTIONAL MATCH (a:KnowledgeItem {projectId: $projectId, mysqlId: $sourceId}) "
            + "OPTIONAL MATCH (b:KnowledgeItem {projectId: $projectId, mysqlId: $targetId}) "
            + "RETURN a IS NOT NULL AS aExists, b IS NOT NULL AS bExists, "
            + "       coalesce(a.active, false) AS aActive, coalesce(b.active, false) AS bActive";

    private static final String RELATION_DELETE = "MATCH (r:KNOWLEDGE_RELATION {projectId: $projectId, relationId: $relationId}) "
            + "WHERE r.projectionVersion < $projectionVersion "
            + "SET r.active = false, r.projectionVersion = $projectionVersion, r.updatedAt = $updatedAt "
            + "RETURN count(r) AS applied";

    private static final String RELATION_DELETE_TOMBSTONE = "MATCH (a:KnowledgeItem {projectId: $projectId, mysqlId: $sourceId}) "
            + "MATCH (b:KnowledgeItem {projectId: $projectId, mysqlId: $targetId}) "
            + "MERGE (a)-[r:KNOWLEDGE_RELATION {projectId: $projectId, relationId: $relationId}]->(b) "
            + "ON CREATE SET r.projectionVersion = -1 "
            + "WITH r WHERE r.projectionVersion < $projectionVersion "
            + "SET r.sourceId = $sourceId, r.targetId = $targetId, r.active = false, "
            + "    r.projectionVersion = $projectionVersion, r.updatedAt = $updatedAt";

    private static final String CLEAR_PROJECT_NODES = "MATCH (n:KnowledgeItem {projectId: $projectId}) DETACH DELETE n";

    private static final String CLEAR_PROJECT_RELATIONS = "MATCH ()-[r:KNOWLEDGE_RELATION {projectId: $projectId}]->() DELETE r";

    private static final String FORCE_NODE_UPSERT = "MERGE (n:KnowledgeItem {projectId: $projectId, mysqlId: $mysqlId}) "
            + "SET n.knowledgeType = $knowledgeType, n.title = $title, n.alias = $alias, "
            + "    n.reviewStatus = $reviewStatus, n.confidence = $confidence, n.summary = $summary, "
            + "    n.active = $active, n.projectionVersion = $projectionVersion, n.updatedAt = $updatedAt";

    private static final String FORCE_NODE_TOMBSTONE = "MATCH (n:KnowledgeItem {projectId: $projectId, mysqlId: $mysqlId}) "
            + "SET n.active = false, "
            + "    n.projectionVersion = CASE WHEN n.projectionVersion IS NULL OR n.projectionVersion < $projectionVersion "
            + "        THEN $projectionVersion ELSE n.projectionVersion END, "
            + "    n.updatedAt = $updatedAt";

    private static final String DELETE_CONFLICT_RELATION = "MATCH ()-[r:KNOWLEDGE_RELATION {relationId: $relationId}]-() "
            + "WHERE r.projectId <> $projectId OR r.sourceId <> $sourceId OR r.targetId <> $targetId "
            + "DELETE r";

    private static final String FORCE_RELATION_UPSERT = "MATCH (a:KnowledgeItem {projectId: $projectId, mysqlId: $sourceId, active: true}) "
            + "MATCH (b:KnowledgeItem {projectId: $projectId, mysqlId: $targetId, active: true}) "
            + "MERGE (a)-[r:KNOWLEDGE_RELATION {projectId: $projectId, relationId: $relationId}]->(b) "
            + "SET r.sourceId = $sourceId, r.targetId = $targetId, r.relationType = $relationType, "
            + "    r.label = $label, r.description = $description, r.confidence = $confidence, "
            + "    r.judgmentType = $judgmentType, r.reviewStatus = $reviewStatus, r.paperId = $paperId, "
            + "    r.evidencePage = $evidencePage, r.evidenceChunkId = $evidenceChunkId, "
            + "    r.active = $active, r.projectionVersion = $projectionVersion, r.updatedAt = $updatedAt "
            + "RETURN count(r) AS applied";

    private static final String FORCE_RELATION_TOMBSTONE = "MATCH (r:KNOWLEDGE_RELATION {relationId: $relationId}) "
            + "SET r.active = false, "
            + "    r.projectionVersion = CASE WHEN r.projectionVersion IS NULL OR r.projectionVersion < $projectionVersion "
            + "        THEN $projectionVersion ELSE r.projectionVersion END, "
            + "    r.updatedAt = $updatedAt";

    private final Neo4jClient neo4jClient;

    public Neo4jGraphWriter(Neo4jClient neo4jClient) {
        this.neo4jClient = neo4jClient;
    }

    /** 单事务执行一个完整批次的 Outbox 事件 */
    public void applyBatch(List<GraphOutboxEvent> events) {
        try (Session session = neo4jClient.openSession()) {
            session.executeWrite(tx -> {
                for (GraphOutboxEvent event : events) {
                    applyEvent(tx, event);
                }
                return null;
            });
        }
    }

    private void applyEvent(TransactionContext tx, GraphOutboxEvent event) {
        Map<String, Object> payload = parsePayload(event.getPayload());
        String projectId = stringValue(payload.get("projectId"));
        if (projectId == null) {
            projectId = String.valueOf(event.getProjectId());
        }
        switch (event.getEventType()) {
            case "node.upsert" -> tx.run(NODE_UPSERT, nodeParams(projectId, payload)).consume();
            case "node.delete" -> {
                Map<String, Object> params = tombstoneNodeParams(projectId, payload);
                tx.run(NODE_DELETE, params).consume();
                tx.run(NODE_DISABLE_RELATIONS, params).consume();
            }
            case "relation.upsert" -> applyRelationUpsert(tx, projectId, payload);
            case "relation.delete" -> applyRelationDelete(tx, projectId, payload);
            default -> throw new IllegalStateException("不支持的投影事件类型：" + event.getEventType());
        }
    }

    private void applyRelationUpsert(TransactionContext tx, String projectId, Map<String, Object> payload) {
        Map<String, Object> params = relationParams(projectId, payload);
        long applied = appliedCount(tx.run(RELATION_UPSERT, params));
        if (applied > 0) {
            return;
        }
        // 未应用：区分旧版本幂等跳过与端点缺失（后者需要重试）
        List<Record> records = tx.run(RELATION_ENDPOINT_CHECK, params).list();
        if (records.isEmpty()) {
            throw new EndpointMissingException("关系端点缺失 relationId=" + payload.get("relationId"));
        }
        Record record = records.get(0);
        boolean exists = record.get("aExists").asBoolean() && record.get("bExists").asBoolean();
        boolean active = record.get("aActive").asBoolean() && record.get("bActive").asBoolean();
        if (!exists || !active) {
            throw new EndpointMissingException("关系端点不存在或未激活 relationId=" + payload.get("relationId")
                    + " sourceId=" + payload.get("sourceId") + " targetId=" + payload.get("targetId"));
        }
    }

    private void applyRelationDelete(TransactionContext tx, String projectId, Map<String, Object> payload) {
        Map<String, Object> params = relationDeleteParams(projectId, payload);
        long applied = appliedCount(tx.run(RELATION_DELETE, params));
        if (applied > 0) {
            return;
        }
        // 关系从未投影时补写墓碑，防止更旧版本的 upsert 在乱序到达时复活对象
        if (params.get("sourceId") != null && params.get("targetId") != null) {
            tx.run(RELATION_DELETE_TOMBSTONE, params).consume();
        }
    }

    /** 全量回填：版本保护的节点快照写入 */
    public void applyNodeSnapshots(Long projectId, List<KnowledgeItem> items) {
        if (items.isEmpty()) {
            return;
        }
        try (Session session = neo4jClient.openSession()) {
            session.executeWrite(tx -> {
                for (KnowledgeItem item : items) {
                    tx.run(NODE_UPSERT, nodeParams(String.valueOf(projectId), item)).consume();
                }
                return null;
            });
        }
    }

    /** 全量回填：版本保护的关系快照写入，端点缺失时跳过并返回实际写入数 */
    public int applyRelationSnapshots(Long projectId, List<KnowledgeRelation> relations) {
        if (relations.isEmpty()) {
            return 0;
        }
        try (Session session = neo4jClient.openSession()) {
            return session.executeWrite(tx -> {
                int applied = 0;
                for (KnowledgeRelation relation : relations) {
                    applied += (int) appliedCount(tx.run(RELATION_UPSERT,
                            relationParams(String.valueOf(projectId), relation)));
                }
                return applied;
            });
        }
    }

    /** 项目级重建：清空项目子图 */
    public void clearProject(Long projectId) {
        try (Session session = neo4jClient.openSession()) {
            session.executeWrite(tx -> {
                Map<String, Object> params = Map.of("projectId", String.valueOf(projectId));
                tx.run(CLEAR_PROJECT_NODES, params).consume();
                tx.run(CLEAR_PROJECT_RELATIONS, params).consume();
                return null;
            });
        }
    }

    /** 对账修复：按 MySQL 当前状态强制重写节点 */
    public void forceUpsertNodes(Long projectId, List<KnowledgeItem> items) {
        if (items.isEmpty()) {
            return;
        }
        try (Session session = neo4jClient.openSession()) {
            session.executeWrite(tx -> {
                for (KnowledgeItem item : items) {
                    tx.run(FORCE_NODE_UPSERT, nodeParams(String.valueOf(projectId), item)).consume();
                }
                return null;
            });
        }
    }

    /** 对账修复：停用 Neo4j 中多余的活跃节点 */
    public void forceTombstoneNodes(Long projectId, Map<Long, Long> nodeIdToVersion) {
        if (nodeIdToVersion.isEmpty()) {
            return;
        }
        try (Session session = neo4jClient.openSession()) {
            session.executeWrite(tx -> {
                for (Map.Entry<Long, Long> entry : nodeIdToVersion.entrySet()) {
                    Map<String, Object> params = new HashMap<>();
                    params.put("projectId", String.valueOf(projectId));
                    params.put("mysqlId", String.valueOf(entry.getKey()));
                    params.put("projectionVersion", entry.getValue() == null ? 0L : entry.getValue());
                    params.put("updatedAt", LocalDateTime.now().toString());
                    tx.run(FORCE_NODE_TOMBSTONE, params).consume();
                }
                return null;
            });
        }
    }

    /** 对账修复：按 MySQL 当前状态强制重写关系（先清理端点/项目归属冲突的旧边） */
    public int forceUpsertRelations(Long projectId, List<KnowledgeRelation> relations) {
        if (relations.isEmpty()) {
            return 0;
        }
        try (Session session = neo4jClient.openSession()) {
            return session.executeWrite(tx -> {
                int applied = 0;
                for (KnowledgeRelation relation : relations) {
                    Map<String, Object> params = relationParams(String.valueOf(projectId), relation);
                    tx.run(DELETE_CONFLICT_RELATION, params).consume();
                    applied += (int) appliedCount(tx.run(FORCE_RELATION_UPSERT, params));
                }
                return applied;
            });
        }
    }

    /** 对账修复：停用 Neo4j 中多余或归属错误的关系 */
    public void forceTombstoneRelations(Map<Long, Long> relationIdToVersion) {
        if (relationIdToVersion.isEmpty()) {
            return;
        }
        try (Session session = neo4jClient.openSession()) {
            session.executeWrite(tx -> {
                for (Map.Entry<Long, Long> entry : relationIdToVersion.entrySet()) {
                    Map<String, Object> params = new HashMap<>();
                    params.put("relationId", String.valueOf(entry.getKey()));
                    params.put("projectionVersion", entry.getValue() == null ? 0L : entry.getValue());
                    params.put("updatedAt", LocalDateTime.now().toString());
                    tx.run(FORCE_RELATION_TOMBSTONE, params).consume();
                }
                return null;
            });
        }
    }

    private long appliedCount(Result result) {
        List<Record> records = result.list();
        if (records.isEmpty()) {
            return 0L;
        }
        return records.get(0).get("applied").asLong();
    }

    private Map<String, Object> nodeParams(String projectId, KnowledgeItem item) {
        Map<String, Object> params = new HashMap<>();
        params.put("projectId", projectId);
        params.put("mysqlId", String.valueOf(item.getId()));
        params.put("knowledgeType", item.getKnowledgeType());
        params.put("title", item.getTitle());
        params.put("alias", item.getAlias());
        params.put("reviewStatus", item.getReviewStatus());
        params.put("confidence", item.getConfidence() == null ? null : item.getConfidence().doubleValue());
        params.put("summary", truncate(item.getContent(), SUMMARY_MAX_LENGTH));
        params.put("active", true);
        params.put("projectionVersion", item.getProjectionVersion() == null ? 0L : item.getProjectionVersion());
        params.put("updatedAt", timestamp(item.getUpdatedAt()));
        return params;
    }

    private Map<String, Object> nodeParams(String projectId, Map<String, Object> payload) {
        Map<String, Object> params = new HashMap<>();
        params.put("projectId", projectId);
        params.put("mysqlId", stringValue(payload.get("mysqlId")));
        params.put("knowledgeType", stringValue(payload.get("knowledgeType")));
        params.put("title", stringValue(payload.get("title")));
        params.put("alias", stringValue(payload.get("alias")));
        params.put("reviewStatus", stringValue(payload.get("reviewStatus")));
        params.put("confidence", doubleValue(payload.get("confidence")));
        params.put("summary", stringValue(payload.get("summary")));
        params.put("active", !Boolean.FALSE.equals(payload.get("active")));
        params.put("projectionVersion", longValue(payload.get("projectionVersion"), 0L));
        params.put("updatedAt", timestampValue(payload.get("updatedAt")));
        return params;
    }

    private Map<String, Object> tombstoneNodeParams(String projectId, Map<String, Object> payload) {
        Map<String, Object> params = new HashMap<>();
        params.put("projectId", projectId);
        params.put("mysqlId", stringValue(payload.get("mysqlId")));
        params.put("projectionVersion", longValue(payload.get("projectionVersion"), 0L));
        params.put("updatedAt", timestampValue(payload.get("updatedAt")));
        return params;
    }

    private Map<String, Object> relationParams(String projectId, KnowledgeRelation relation) {
        Map<String, Object> params = new HashMap<>();
        params.put("projectId", projectId);
        params.put("relationId", String.valueOf(relation.getId()));
        params.put("sourceId", String.valueOf(relation.getSourceKnowledgeId()));
        params.put("targetId", String.valueOf(relation.getTargetKnowledgeId()));
        params.put("relationType", relation.getRelationType());
        params.put("label", relation.getLabel());
        params.put("description", relation.getDescription());
        params.put("confidence", relation.getConfidence() == null ? null : relation.getConfidence().doubleValue());
        params.put("judgmentType", relation.getJudgmentType());
        params.put("reviewStatus", relation.getReviewStatus());
        params.put("paperId", relation.getPaperId() == null ? null : String.valueOf(relation.getPaperId()));
        params.put("evidencePage", relation.getEvidencePage() == null ? null : relation.getEvidencePage().longValue());
        params.put("evidenceChunkId",
                relation.getEvidenceChunkId() == null ? null : String.valueOf(relation.getEvidenceChunkId()));
        params.put("active", true);
        params.put("projectionVersion", relation.getProjectionVersion() == null ? 0L : relation.getProjectionVersion());
        params.put("updatedAt", timestamp(relation.getUpdatedAt()));
        return params;
    }

    private Map<String, Object> relationParams(String projectId, Map<String, Object> payload) {
        Map<String, Object> params = new HashMap<>();
        params.put("projectId", projectId);
        params.put("relationId", stringValue(payload.get("relationId")));
        params.put("sourceId", stringValue(payload.get("sourceId")));
        params.put("targetId", stringValue(payload.get("targetId")));
        params.put("relationType", stringValue(payload.get("relationType")));
        params.put("label", stringValue(payload.get("label")));
        params.put("description", stringValue(payload.get("description")));
        params.put("confidence", doubleValue(payload.get("confidence")));
        params.put("judgmentType", stringValue(payload.get("judgmentType")));
        params.put("reviewStatus", stringValue(payload.get("reviewStatus")));
        params.put("paperId", stringValue(payload.get("paperId")));
        params.put("evidencePage", longOrNull(payload.get("evidencePage")));
        params.put("evidenceChunkId", stringValue(payload.get("evidenceChunkId")));
        params.put("active", !Boolean.FALSE.equals(payload.get("active")));
        params.put("projectionVersion", longValue(payload.get("projectionVersion"), 0L));
        params.put("updatedAt", timestampValue(payload.get("updatedAt")));
        return params;
    }

    private Map<String, Object> relationDeleteParams(String projectId, Map<String, Object> payload) {
        Map<String, Object> params = new HashMap<>();
        params.put("projectId", projectId);
        params.put("relationId", stringValue(payload.get("relationId")));
        params.put("sourceId", stringValue(payload.get("sourceId")));
        params.put("targetId", stringValue(payload.get("targetId")));
        params.put("projectionVersion", longValue(payload.get("projectionVersion"), 0L));
        params.put("updatedAt", timestampValue(payload.get("updatedAt")));
        return params;
    }

    private Map<String, Object> parsePayload(String payload) {
        if (payload == null || payload.isBlank()) {
            return new LinkedHashMap<>();
        }
        Map<?, ?> parsed = JsonUtils.fromJson(payload, Map.class);
        Map<String, Object> result = new LinkedHashMap<>();
        if (parsed != null) {
            parsed.forEach((key, value) -> result.put(String.valueOf(key), value));
        }
        return result;
    }

    private String stringValue(Object value) {
        if (value == null) {
            return null;
        }
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? null : text;
    }

    private long longValue(Object value, long fallback) {
        Long parsed = longOrNull(value);
        return parsed == null ? fallback : parsed;
    }

    private Long longOrNull(Object value) {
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

    private Double doubleValue(Object value) {
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return Double.parseDouble(text.trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private String timestamp(LocalDateTime value) {
        return (value == null ? LocalDateTime.now() : value).toString();
    }

    private String timestampValue(Object value) {
        String text = stringValue(value);
        return text == null ? LocalDateTime.now().toString() : text;
    }

    private String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() > max ? value.substring(0, max) : value;
    }
}
