package com.researchos.graph.projection;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.researchos.graph.KnowledgeRelation;
import com.researchos.graph.mapper.KnowledgeRelationMapper;
import com.researchos.graph.neo4j.Neo4jClient;
import com.researchos.graph.neo4j.Neo4jGraphWriter;
import com.researchos.knowledge.KnowledgeItem;
import com.researchos.knowledge.mapper.KnowledgeItemMapper;
import org.neo4j.driver.Record;
import org.neo4j.driver.Value;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 图谱投影对账与自检：以 MySQL 为唯一事实源，比对 Neo4j 当前状态，差异回 MySQL 取正确状态后重投影。
 *
 * <p>检查项覆盖节点/关系数量、缺失与多余对象、属性摘要、关系端点、项目归属、投影版本、
 * 孤立关系、墓碑残留与证据引用（关系 ID 可在 MySQL 找到）。</p>
 */
@Service
public class GraphReconciliationService {

    private static final int SUMMARY_MAX_LENGTH = 500;

    private final Neo4jClient neo4jClient;
    private final Neo4jGraphWriter writer;
    private final KnowledgeItemMapper itemMapper;
    private final KnowledgeRelationMapper relationMapper;

    public GraphReconciliationService(Neo4jClient neo4jClient, Neo4jGraphWriter writer,
                                      KnowledgeItemMapper itemMapper,
                                      KnowledgeRelationMapper relationMapper) {
        this.neo4jClient = neo4jClient;
        this.writer = writer;
        this.itemMapper = itemMapper;
        this.relationMapper = relationMapper;
    }

    public ReconcileResult reconcile(Long projectId) {
        Expected expected = loadExpected(projectId);
        Snapshot actual = loadActual(projectId);
        Diff diff = compare(projectId, expected, actual, true);
        int repaired = 0;
        if (diff.hasRepair()) {
            repaired = repair(projectId, diff);
        }
        Snapshot after = loadActual(projectId);
        Diff remaining = compare(projectId, expected, after, false);
        return new ReconcileResult(diff.totalDiff(), repaired, remaining.totalDiff(),
                diff.nodeMissing, diff.nodeExtra, diff.nodeAttrMismatch,
                diff.relationMissing, diff.relationExtra, diff.relationAttrMismatch,
                diff.relationEndpointMismatch, diff.projectMismatch, diff.versionLag,
                diff.orphanRelations, diff.tombstoneResidual, diff.evidenceMissing);
    }

    /** 基础查询、空图与项目隔离自检 */
    public SelfCheckResult selfCheck(Long projectId) {
        try {
            Map<String, Object> projectParams = Map.of("projectId", String.valueOf(projectId));
            long activeNodes = queryLong("MATCH (n:KnowledgeItem {projectId: $projectId, active: true}) "
                    + "RETURN count(n) AS c", projectParams);
            if (activeNodes == 0) {
                long activeRelations = queryLong("MATCH (a:KnowledgeItem {projectId: $projectId, active: true})"
                        + "-[r:KNOWLEDGE_RELATION {projectId: $projectId, active: true}]->"
                        + "(b:KnowledgeItem {projectId: $projectId, active: true}) "
                        + "RETURN count(r) AS c", projectParams);
                if (activeRelations != 0) {
                    return new SelfCheckResult(false, "空图校验失败：存在无节点项目的关系 " + activeRelations);
                }
                return new SelfCheckResult(true, null);
            }
            List<Record> sample = neo4jClient.query("MATCH (n:KnowledgeItem {projectId: $projectId, active: true}) "
                    + "RETURN n.mysqlId AS id LIMIT 1", projectParams);
            if (sample.isEmpty()) {
                return new SelfCheckResult(false, "基础查询自检失败：未读取到样例节点");
            }
            String sampleId = text(sample.get(0).get("id"));
            // 图谱视图基础查询
            neo4jClient.query("MATCH (n:KnowledgeItem) WHERE n.projectId = $projectId AND n.active = true "
                    + "RETURN n.mysqlId AS id ORDER BY toInteger(n.mysqlId) DESC LIMIT 1", projectParams);
            // 邻域查询
            Map<String, Object> centerParams = new HashMap<>(projectParams);
            centerParams.put("centerId", sampleId);
            neo4jClient.query("MATCH (c:KnowledgeItem {projectId: $projectId, mysqlId: $centerId, active: true}) "
                    + "MATCH path = (c)-[rels:KNOWLEDGE_RELATION*1..1]-(m:KnowledgeItem) "
                    + "WHERE all(r IN rels WHERE r.projectId = $projectId AND r.active = true "
                    + "AND r.reviewStatus = 'APPROVED') "
                    + "AND m.projectId = $projectId AND m.active = true RETURN count(path) AS c", centerParams);
            // 路径查询（有活跃关系时执行一次）
            List<Record> relations = neo4jClient.query(
                    "MATCH (a:KnowledgeItem {projectId: $projectId, active: true})"
                            + "-[r:KNOWLEDGE_RELATION {projectId: $projectId, active: true}]->"
                            + "(b:KnowledgeItem {projectId: $projectId, active: true}) "
                            + "WHERE r.reviewStatus = 'APPROVED' "
                            + "RETURN a.mysqlId AS sourceId, b.mysqlId AS targetId LIMIT 1", projectParams);
            if (!relations.isEmpty()) {
                Map<String, Object> pathParams = new HashMap<>(projectParams);
                pathParams.put("sourceId", text(relations.get(0).get("sourceId")));
                pathParams.put("targetId", text(relations.get(0).get("targetId")));
                neo4jClient.query("MATCH (a:KnowledgeItem {projectId: $projectId, mysqlId: $sourceId, active: true}) "
                        + "MATCH (b:KnowledgeItem {projectId: $projectId, mysqlId: $targetId, active: true}) "
                        + "MATCH path = (a)-[rels:KNOWLEDGE_RELATION*1..3]-(b) "
                        + "WHERE all(r IN rels WHERE r.projectId = $projectId AND r.active = true "
                        + "AND r.reviewStatus = 'APPROVED') "
                        + "AND all(n IN nodes(path) WHERE n.projectId = $projectId AND n.active = true) "
                        + "RETURN count(path) AS c", pathParams);
            }
            // 项目权限隔离：用其他项目上下文查询同一节点必须为空
            Map<String, Object> isolationParams = new HashMap<>();
            isolationParams.put("projectId", String.valueOf(projectId == -1L ? -2L : -1L));
            isolationParams.put("mysqlId", sampleId);
            long leaked = queryLong("MATCH (n:KnowledgeItem {projectId: $projectId, mysqlId: $mysqlId}) "
                    + "RETURN count(n) AS c", isolationParams);
            if (leaked != 0) {
                return new SelfCheckResult(false, "项目权限隔离自检失败");
            }
            return new SelfCheckResult(true, null);
        } catch (RuntimeException ex) {
            return new SelfCheckResult(false, "基础查询自检失败：" + ex.getMessage());
        }
    }

    private long queryLong(String cypher, Map<String, Object> params) {
        List<Record> records = neo4jClient.query(cypher, params);
        if (records.isEmpty()) {
            return 0L;
        }
        Value value = records.get(0).get("c");
        return value == null || value.isNull() ? 0L : value.asLong();
    }

    private Expected loadExpected(Long projectId) {
        List<KnowledgeItem> items = itemMapper.selectList(new LambdaQueryWrapper<KnowledgeItem>()
                .eq(KnowledgeItem::getProjectId, projectId)
                .eq(KnowledgeItem::getDeleted, 0L)
                .orderByAsc(KnowledgeItem::getId));
        Map<Long, KnowledgeItem> nodeMap = new LinkedHashMap<>();
        items.forEach(item -> nodeMap.put(item.getId(), item));
        List<KnowledgeRelation> relations = relationMapper.selectList(new LambdaQueryWrapper<KnowledgeRelation>()
                .eq(KnowledgeRelation::getProjectId, projectId)
                .eq(KnowledgeRelation::getDeleted, 0L)
                .eq(KnowledgeRelation::getReviewStatus, "APPROVED")
                .orderByAsc(KnowledgeRelation::getId));
        Map<Long, KnowledgeRelation> relationMap = new LinkedHashMap<>();
        for (KnowledgeRelation relation : relations) {
            if (nodeMap.containsKey(relation.getSourceKnowledgeId())
                    && nodeMap.containsKey(relation.getTargetKnowledgeId())) {
                relationMap.put(relation.getId(), relation);
            }
        }
        return new Expected(nodeMap, relationMap);
    }

    private Snapshot loadActual(Long projectId) {
        Map<String, Object> params = Map.of("projectId", String.valueOf(projectId));
        List<Record> nodeRecords = neo4jClient.query(
                "MATCH (n:KnowledgeItem {projectId: $projectId}) "
                        + "RETURN n.mysqlId AS id, n.title AS title, n.alias AS alias, "
                        + "n.knowledgeType AS knowledgeType, n.reviewStatus AS reviewStatus, "
                        + "n.confidence AS confidence, n.summary AS summary, n.active AS active, "
                        + "n.projectionVersion AS projectionVersion", params);
        Map<Long, ActualNode> nodes = new LinkedHashMap<>();
        for (Record record : nodeRecords) {
            Long id = longValue(record.get("id"));
            if (id == null) {
                continue;
            }
            nodes.put(id, new ActualNode(id, text(record.get("title")), text(record.get("alias")),
                    text(record.get("knowledgeType")), text(record.get("reviewStatus")),
                    doubleValue(record.get("confidence")), text(record.get("summary")),
                    boolValue(record.get("active")), longOrZero(record.get("projectionVersion"))));
        }
        List<Record> relationRecords = neo4jClient.query(
                "MATCH (a:KnowledgeItem)-[r:KNOWLEDGE_RELATION]->(b:KnowledgeItem) "
                        + "WHERE r.projectId = $projectId OR a.projectId = $projectId OR b.projectId = $projectId "
                        + "RETURN r.relationId AS id, r.projectId AS projectId, "
                        + "a.projectId AS sourceProjectId, b.projectId AS targetProjectId, "
                        + "a.mysqlId AS actualSourceId, b.mysqlId AS actualTargetId, "
                        + "r.sourceId AS sourceId, r.targetId AS targetId, r.relationType AS relationType, "
                        + "r.label AS label, r.description AS description, r.confidence AS confidence, "
                        + "r.judgmentType AS judgmentType, r.reviewStatus AS reviewStatus, "
                        + "r.paperId AS paperId, r.evidencePage AS evidencePage, "
                        + "r.evidenceChunkId AS evidenceChunkId, r.active AS active, "
                        + "r.projectionVersion AS projectionVersion", params);
        Map<Long, ActualRelation> relations = new LinkedHashMap<>();
        for (Record record : relationRecords) {
            Long id = longValue(record.get("id"));
            if (id == null) {
                continue;
            }
            relations.put(id, new ActualRelation(id, text(record.get("projectId")),
                    text(record.get("sourceProjectId")), text(record.get("targetProjectId")),
                    text(record.get("actualSourceId")), text(record.get("actualTargetId")),
                    text(record.get("sourceId")), text(record.get("targetId")),
                    text(record.get("relationType")), text(record.get("label")),
                    text(record.get("description")), doubleValue(record.get("confidence")),
                    text(record.get("judgmentType")), text(record.get("reviewStatus")),
                    text(record.get("paperId")), longOrNull(record.get("evidencePage")),
                    text(record.get("evidenceChunkId")), boolValue(record.get("active")),
                    longOrZero(record.get("projectionVersion"))));
        }
        return new Snapshot(nodes, relations);
    }

    private Diff compare(Long projectId, Expected expected, Snapshot actual, boolean collectRepairs) {
        Diff diff = new Diff(collectRepairs);
        String expectedProject = String.valueOf(projectId);
        Set<Long> actualActiveNodeIds = new HashSet<>();
        actual.nodes.forEach((id, node) -> {
            if (node.active()) {
                actualActiveNodeIds.add(id);
            }
        });

        for (Map.Entry<Long, KnowledgeItem> entry : expected.nodes.entrySet()) {
            Long id = entry.getKey();
            KnowledgeItem item = entry.getValue();
            ActualNode node = actual.nodes.get(id);
            if (node == null) {
                diff.nodeMissing++;
                diff.addNodeUpsert(item);
                continue;
            }
            if (!node.active()) {
                diff.tombstoneResidual++;
                diff.addNodeUpsert(item);
                continue;
            }
            boolean attrDiff = !Objects.equals(nullToEmpty(node.title()), nullToEmpty(item.getTitle()))
                    || !Objects.equals(nullToEmpty(node.alias()), nullToEmpty(item.getAlias()))
                    || !Objects.equals(nullToEmpty(node.knowledgeType()), nullToEmpty(item.getKnowledgeType()))
                    || !Objects.equals(nullToEmpty(node.reviewStatus()), nullToEmpty(item.getReviewStatus()))
                    || !confidenceEquals(node.confidence(), item.getConfidence())
                    || !Objects.equals(nullToEmpty(node.summary()), nullToEmpty(truncate(item.getContent())));
            if (attrDiff) {
                diff.nodeAttrMismatch++;
                diff.addNodeUpsert(item);
            }
            long expectedVersion = item.getProjectionVersion() == null ? 0L : item.getProjectionVersion();
            if (node.projectionVersion() < expectedVersion) {
                diff.versionLag++;
                diff.addNodeUpsert(item);
            }
        }
        for (Map.Entry<Long, ActualNode> entry : actual.nodes.entrySet()) {
            if (entry.getValue().active() && !expected.nodes.containsKey(entry.getKey())) {
                diff.nodeExtra++;
                diff.addNodeTombstone(entry.getKey(), deletedNodeVersion(entry.getKey()));
            }
        }

        for (Map.Entry<Long, KnowledgeRelation> entry : expected.relations.entrySet()) {
            Long id = entry.getKey();
            KnowledgeRelation relation = entry.getValue();
            ActualRelation row = actual.relations.get(id);
            if (row == null) {
                diff.relationMissing++;
                diff.addRelationUpsert(relation);
                continue;
            }
            if (!row.active()) {
                diff.tombstoneResidual++;
                diff.addRelationUpsert(relation);
                continue;
            }
            boolean projectMismatch = !expectedProject.equals(row.projectId())
                    || !expectedProject.equals(row.sourceProjectId())
                    || !expectedProject.equals(row.targetProjectId());
            if (projectMismatch) {
                diff.projectMismatch++;
                diff.addRelationUpsert(relation);
            }
            boolean endpointMismatch = !String.valueOf(relation.getSourceKnowledgeId()).equals(row.sourceId())
                    || !String.valueOf(relation.getTargetKnowledgeId()).equals(row.targetId())
                    || !String.valueOf(relation.getSourceKnowledgeId()).equals(row.actualSourceId())
                    || !String.valueOf(relation.getTargetKnowledgeId()).equals(row.actualTargetId());
            if (endpointMismatch) {
                diff.relationEndpointMismatch++;
                diff.addRelationUpsert(relation);
            }
            if (!projectMismatch && !endpointMismatch && !relationAttrEquals(row, relation)) {
                diff.relationAttrMismatch++;
                diff.addRelationUpsert(relation);
            }
            long expectedVersion = relation.getProjectionVersion() == null ? 0L : relation.getProjectionVersion();
            if (row.projectionVersion() < expectedVersion) {
                diff.versionLag++;
                diff.addRelationUpsert(relation);
            }
            if (!actualActiveNodeIds.contains(relation.getSourceKnowledgeId())
                    || !actualActiveNodeIds.contains(relation.getTargetKnowledgeId())) {
                diff.orphanRelations++;
            }
        }
        for (Map.Entry<Long, ActualRelation> entry : actual.relations.entrySet()) {
            Long id = entry.getKey();
            ActualRelation row = entry.getValue();
            if (!row.active() || expected.relations.containsKey(id)) {
                continue;
            }
            KnowledgeRelation mysqlRelation = relationMapper.selectById(id);
            if (mysqlRelation == null) {
                diff.evidenceMissing++;
            } else {
                diff.relationExtra++;
            }
            diff.addRelationTombstone(id, mysqlRelation == null ? 0L
                    : (mysqlRelation.getProjectionVersion() == null ? 0L : mysqlRelation.getProjectionVersion()));
            boolean wrongProject = !expectedProject.equals(row.projectId())
                    || !expectedProject.equals(row.sourceProjectId())
                    || !expectedProject.equals(row.targetProjectId());
            if (wrongProject) {
                diff.projectMismatch++;
            }
            Long sourceNodeId = longValueFromText(row.actualSourceId());
            Long targetNodeId = longValueFromText(row.actualTargetId());
            if (sourceNodeId == null || targetNodeId == null
                    || !actualActiveNodeIds.contains(sourceNodeId)
                    || !actualActiveNodeIds.contains(targetNodeId)) {
                diff.orphanRelations++;
            }
        }
        return diff;
    }

    private boolean relationAttrEquals(ActualRelation row, KnowledgeRelation relation) {
        return Objects.equals(nullToEmpty(row.relationType()), nullToEmpty(relation.getRelationType()))
                && Objects.equals(nullToEmpty(row.label()), nullToEmpty(relation.getLabel()))
                && Objects.equals(nullToEmpty(row.description()), nullToEmpty(relation.getDescription()))
                && confidenceEquals(row.confidence(), relation.getConfidence())
                && Objects.equals(nullToEmpty(row.judgmentType()), nullToEmpty(relation.getJudgmentType()))
                && Objects.equals(nullToEmpty(row.reviewStatus()), nullToEmpty(relation.getReviewStatus()))
                && Objects.equals(nullToEmpty(row.paperId()),
                relation.getPaperId() == null ? "" : String.valueOf(relation.getPaperId()))
                && Objects.equals(row.evidencePage(), relation.getEvidencePage() == null
                ? null : relation.getEvidencePage().longValue())
                && Objects.equals(nullToEmpty(row.evidenceChunkId()),
                relation.getEvidenceChunkId() == null ? "" : String.valueOf(relation.getEvidenceChunkId()));
    }

    private int repair(Long projectId, Diff diff) {
        int repaired = 0;
        writer.forceUpsertNodes(projectId, new ArrayList<>(diff.nodesToUpsert.values()));
        repaired += diff.nodesToUpsert.size();
        writer.forceTombstoneNodes(projectId, diff.nodesToTombstone);
        repaired += diff.nodesToTombstone.size();
        writer.forceUpsertRelations(projectId, new ArrayList<>(diff.relationsToUpsert.values()));
        repaired += diff.relationsToUpsert.size();
        writer.forceTombstoneRelations(diff.relationsToTombstone);
        repaired += diff.relationsToTombstone.size();
        return repaired;
    }

    private long deletedNodeVersion(Long nodeId) {
        KnowledgeItem row = itemMapper.selectById(nodeId);
        if (row == null || row.getProjectionVersion() == null) {
            return 0L;
        }
        return row.getProjectionVersion();
    }

    private boolean confidenceEquals(Double actual, BigDecimal expected) {
        if (actual == null && expected == null) {
            return true;
        }
        if (actual == null || expected == null) {
            return false;
        }
        return Math.abs(actual - expected.doubleValue()) < 1e-6;
    }

    private String truncate(String value) {
        if (value == null) {
            return null;
        }
        return value.length() > SUMMARY_MAX_LENGTH ? value.substring(0, SUMMARY_MAX_LENGTH) : value;
    }

    private String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private String text(Value value) {
        if (value == null || value.isNull()) {
            return null;
        }
        Object raw = value.asObject();
        return raw == null ? null : String.valueOf(raw);
    }

    private Double doubleValue(Value value) {
        if (value == null || value.isNull()) {
            return null;
        }
        Object raw = value.asObject();
        if (raw instanceof Number number) {
            return number.doubleValue();
        }
        try {
            return Double.parseDouble(String.valueOf(raw));
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private boolean boolValue(Value value) {
        return value != null && !value.isNull() && value.asBoolean();
    }

    private Long longOrNull(Value value) {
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

    private Long longValue(Value value) {
        return longOrNull(value);
    }

    private long longOrZero(Value value) {
        Long parsed = longOrNull(value);
        return parsed == null ? 0L : parsed;
    }

    private Long longValueFromText(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(text.trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    public record ReconcileResult(int totalDiff, int repaired, int remainingDiff,
                                  int nodeMissing, int nodeExtra, int nodeAttrMismatch,
                                  int relationMissing, int relationExtra, int relationAttrMismatch,
                                  int relationEndpointMismatch, int projectMismatch, int versionLag,
                                  int orphanRelations, int tombstoneResidual, int evidenceMissing) {
    }

    public record SelfCheckResult(boolean passed, String message) {
    }

    private record Expected(Map<Long, KnowledgeItem> nodes, Map<Long, KnowledgeRelation> relations) {
    }

    private record Snapshot(Map<Long, ActualNode> nodes, Map<Long, ActualRelation> relations) {
    }

    private record ActualNode(Long id, String title, String alias, String knowledgeType,
                              String reviewStatus, Double confidence, String summary,
                              boolean active, long projectionVersion) {
    }

    private record ActualRelation(Long id, String projectId, String sourceProjectId, String targetProjectId,
                                  String actualSourceId, String actualTargetId, String sourceId, String targetId,
                                  String relationType, String label, String description, Double confidence,
                                  String judgmentType, String reviewStatus, String paperId, Long evidencePage,
                                  String evidenceChunkId, boolean active, long projectionVersion) {
    }

    private static class Diff {

        private int nodeMissing;
        private int nodeExtra;
        private int nodeAttrMismatch;
        private int relationMissing;
        private int relationExtra;
        private int relationAttrMismatch;
        private int relationEndpointMismatch;
        private int projectMismatch;
        private int versionLag;
        private int orphanRelations;
        private int tombstoneResidual;
        private int evidenceMissing;
        private final Map<Long, KnowledgeItem> nodesToUpsert = new LinkedHashMap<>();
        private final Map<Long, Long> nodesToTombstone = new LinkedHashMap<>();
        private final Map<Long, KnowledgeRelation> relationsToUpsert = new LinkedHashMap<>();
        private final Map<Long, Long> relationsToTombstone = new LinkedHashMap<>();

        private Diff(boolean collectRepairs) {
        }

        private void addNodeUpsert(KnowledgeItem item) {
            nodesToUpsert.put(item.getId(), item);
        }

        private void addNodeTombstone(Long nodeId, long version) {
            nodesToTombstone.putIfAbsent(nodeId, version);
        }

        private void addRelationUpsert(KnowledgeRelation relation) {
            relationsToUpsert.put(relation.getId(), relation);
        }

        private void addRelationTombstone(Long relationId, long version) {
            relationsToTombstone.putIfAbsent(relationId, version);
        }

        private boolean hasRepair() {
            return !nodesToUpsert.isEmpty() || !nodesToTombstone.isEmpty()
                    || !relationsToUpsert.isEmpty() || !relationsToTombstone.isEmpty();
        }

        private int totalDiff() {
            return nodesToUpsert.size() + nodesToTombstone.size()
                    + relationsToUpsert.size() + relationsToTombstone.size();
        }
    }
}
