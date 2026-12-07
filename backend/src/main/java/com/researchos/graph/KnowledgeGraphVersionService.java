package com.researchos.graph;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.researchos.audit.AuditService;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.common.util.JsonUtils;
import com.researchos.graph.dto.GraphVersionCompareResponse;
import com.researchos.graph.dto.GraphVersionDetailResponse;
import com.researchos.graph.dto.GraphVersionEdgeItem;
import com.researchos.graph.dto.GraphVersionNodeChange;
import com.researchos.graph.dto.GraphVersionNodeItem;
import com.researchos.graph.dto.GraphVersionResponse;
import com.researchos.graph.mapper.KnowledgeGraphVersionMapper;
import com.researchos.graph.mapper.KnowledgeRelationMapper;
import com.researchos.knowledge.KnowledgeItem;
import com.researchos.knowledge.mapper.KnowledgeItemMapper;
import com.researchos.project.ProjectAccessGuard;
import com.researchos.user.SysUser;
import com.researchos.user.mapper.SysUserMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 知识图谱版本管理：快照、列表、对比与恢复。
 * 快照只包含已审核节点与已确认关系；恢复前自动备份当前图谱，避免不可逆操作。
 */
@Service
public class KnowledgeGraphVersionService {

    private static final String REVIEW_APPROVED = "APPROVED";
    private static final int MAX_NOTE_LENGTH = 500;

    private final KnowledgeGraphVersionMapper versionMapper;
    private final KnowledgeItemMapper itemMapper;
    private final KnowledgeRelationMapper relationMapper;
    private final ProjectAccessGuard accessGuard;
    private final SysUserMapper userMapper;
    private final AuditService auditService;

    public KnowledgeGraphVersionService(KnowledgeGraphVersionMapper versionMapper,
                                        KnowledgeItemMapper itemMapper,
                                        KnowledgeRelationMapper relationMapper,
                                        ProjectAccessGuard accessGuard,
                                        SysUserMapper userMapper,
                                        AuditService auditService) {
        this.versionMapper = versionMapper;
        this.itemMapper = itemMapper;
        this.relationMapper = relationMapper;
        this.accessGuard = accessGuard;
        this.userMapper = userMapper;
        this.auditService = auditService;
    }

    @Transactional(rollbackFor = Exception.class)
    public GraphVersionResponse create(Long projectId, Long userId, String roleCode, String changeNote) {
        accessGuard.require(projectId, userId, roleCode);
        Map<String, Object> snapshot = buildSnapshot(projectId);
        KnowledgeGraphVersion row = new KnowledgeGraphVersion();
        row.setProjectId(projectId);
        row.setVersionNo(nextVersionNo(projectId));
        row.setChangeNote(truncate(trimToNull(changeNote), MAX_NOTE_LENGTH));
        row.setNodeCount(nodesOf(snapshot).size());
        row.setEdgeCount(edgesOf(snapshot).size());
        row.setSnapshot(JsonUtils.toJson(snapshot));
        row.setCreatedBy(userId);
        versionMapper.insert(row);
        auditService.record(userId, "GRAPH_VERSION_CREATE", "PROJECT", projectId,
                Map.of("versionNo", row.getVersionNo()));
        return toResponse(row, userNames(List.of(userId)));
    }

    public List<GraphVersionResponse> list(Long projectId, Long userId, String roleCode) {
        accessGuard.require(projectId, userId, roleCode);
        List<KnowledgeGraphVersion> rows = versionMapper.selectList(
                new LambdaQueryWrapper<KnowledgeGraphVersion>()
                        .eq(KnowledgeGraphVersion::getProjectId, projectId)
                        .eq(KnowledgeGraphVersion::getDeleted, 0L)
                        .orderByDesc(KnowledgeGraphVersion::getVersionNo));
        List<Long> userIds = rows.stream().map(KnowledgeGraphVersion::getCreatedBy)
                .filter(Objects::nonNull).distinct().toList();
        Map<Long, String> names = userNames(userIds);
        return rows.stream().map(row -> toResponse(row, names)).toList();
    }

    public GraphVersionDetailResponse detail(Long projectId, Long versionId, Long userId,
                                             String roleCode) {
        accessGuard.require(projectId, userId, roleCode);
        KnowledgeGraphVersion row = requireVersion(projectId, versionId);
        Map<Long, String> names = userNames(List.of(row.getCreatedBy() == null ? 0L : row.getCreatedBy()));
        return new GraphVersionDetailResponse(row.getId(), row.getVersionNo(), row.getChangeNote(),
                names.getOrDefault(row.getCreatedBy(), "未知用户"), row.getCreatedAt(),
                JsonUtils.fromJson(row.getSnapshot(), Object.class));
    }

    public GraphVersionCompareResponse compare(Long projectId, Long fromId, Long toId, Long userId,
                                               String roleCode) {
        accessGuard.require(projectId, userId, roleCode);
        KnowledgeGraphVersion from = requireVersion(projectId, fromId);
        KnowledgeGraphVersion to = requireVersion(projectId, toId);
        Map<Long, Map<String, Object>> fromNodes = nodeMap(parse(from.getSnapshot()));
        Map<Long, Map<String, Object>> toNodes = nodeMap(parse(to.getSnapshot()));
        Set<String> fromEdges = edgeKeys(parse(from.getSnapshot()));
        Set<String> toEdges = edgeKeys(parse(to.getSnapshot()));
        Map<String, GraphVersionEdgeItem> edgeItemByKey = new LinkedHashMap<>();
        edgesOf(parse(to.getSnapshot())).forEach(edge -> edgeItemByKey.put(edgeKey(edge), toEdgeItem(edge)));
        edgesOf(parse(from.getSnapshot())).forEach(edge -> edgeItemByKey.putIfAbsent(edgeKey(edge), toEdgeItem(edge)));

        List<GraphVersionNodeItem> addedNodes = new ArrayList<>();
        List<GraphVersionNodeItem> removedNodes = new ArrayList<>();
        List<GraphVersionNodeChange> changedNodes = new ArrayList<>();
        for (Map.Entry<Long, Map<String, Object>> entry : toNodes.entrySet()) {
            if (!fromNodes.containsKey(entry.getKey())) {
                addedNodes.add(new GraphVersionNodeItem(entry.getKey(),
                        stringValue(entry.getValue().get("title")),
                        stringValue(entry.getValue().get("knowledgeType"))));
            }
        }
        for (Map.Entry<Long, Map<String, Object>> entry : fromNodes.entrySet()) {
            Map<String, Object> target = toNodes.get(entry.getKey());
            if (target == null) {
                removedNodes.add(new GraphVersionNodeItem(entry.getKey(),
                        stringValue(entry.getValue().get("title")),
                        stringValue(entry.getValue().get("knowledgeType"))));
                continue;
            }
            String before = describeNode(entry.getValue());
            String after = describeNode(target);
            if (!before.equals(after)) {
                changedNodes.add(new GraphVersionNodeChange(entry.getKey(),
                        stringValue(target.get("title")), before, after));
            }
        }
        List<GraphVersionEdgeItem> addedEdges = new ArrayList<>();
        List<GraphVersionEdgeItem> removedEdges = new ArrayList<>();
        for (String key : toEdges) {
            if (!fromEdges.contains(key)) {
                addedEdges.add(edgeItemByKey.get(key));
            }
        }
        for (String key : fromEdges) {
            if (!toEdges.contains(key)) {
                removedEdges.add(edgeItemByKey.get(key));
            }
        }
        Map<Long, String> names = userNames(List.of(
                from.getCreatedBy() == null ? 0L : from.getCreatedBy(),
                to.getCreatedBy() == null ? 0L : to.getCreatedBy()));
        return new GraphVersionCompareResponse(toResponse(from, names), toResponse(to, names),
                addedNodes, removedNodes, changedNodes, addedEdges, removedEdges);
    }

    /**
     * 恢复到指定版本：先自动备份当前图谱，再把快照节点与关系写回。
     * 已删除的历史节点会以新 ID 重建，关系端点按映射同步重写。
     */
    @Transactional(rollbackFor = Exception.class)
    public GraphVersionResponse restore(Long projectId, Long versionId, Long userId, String roleCode) {
        accessGuard.require(projectId, userId, roleCode);
        KnowledgeGraphVersion target = requireVersion(projectId, versionId);
        GraphVersionResponse backup = create(projectId, userId, roleCode,
                "恢复 v" + target.getVersionNo() + " 前自动备份");

        Map<String, Object> snapshot = parse(target.getSnapshot());
        List<Map<String, Object>> snapshotNodes = nodesOf(snapshot);
        Map<Long, Long> idMap = new HashMap<>();
        for (Map<String, Object> node : snapshotNodes) {
            Long oldId = longValue(node.get("id"));
            if (oldId == null) {
                continue;
            }
            KnowledgeItem existing = itemMapper.selectById(oldId);
            boolean reusable = existing != null
                    && (existing.getDeleted() == null || existing.getDeleted() == 0L)
                    && projectId.equals(existing.getProjectId());
            if (reusable) {
                updateNodeFromSnapshot(existing.getId(), node, userId);
                idMap.put(oldId, oldId);
            } else {
                KnowledgeItem created = new KnowledgeItem();
                created.setProjectId(projectId);
                created.setTitle(truncate(stringValue(node.get("title")), 255));
                created.setContent(stringValue(node.get("content")));
                created.setKnowledgeType(stringValue(node.get("knowledgeType")));
                created.setResearchField(stringValue(node.get("researchField")));
                Object tags = node.get("tags");
                created.setTags(tags == null ? null : JsonUtils.toJson(tags));
                created.setSourceType("GRAPH_RESTORE");
                created.setReviewStatus(REVIEW_APPROVED);
                created.setCreatedBy(userId);
                created.setUpdatedBy(userId);
                itemMapper.insert(created);
                idMap.put(oldId, created.getId());
            }
        }

        // 恢复后保留的节点 ID 既可能是原 ID，也可能是重建后的新 ID，统一以映射结果为准
        Set<Long> preservedNodeIds = new HashSet<>(idMap.values());
        List<KnowledgeItem> currentApproved = itemMapper.selectList(
                new LambdaQueryWrapper<KnowledgeItem>()
                        .eq(KnowledgeItem::getProjectId, projectId)
                        .eq(KnowledgeItem::getDeleted, 0L)
                        .eq(KnowledgeItem::getReviewStatus, REVIEW_APPROVED));
        for (KnowledgeItem item : currentApproved) {
            if (!preservedNodeIds.contains(item.getId())) {
                KnowledgeItem patch = new KnowledgeItem();
                patch.setId(item.getId());
                patch.setDeleted(item.getId());
                patch.setUpdatedBy(userId);
                itemMapper.updateById(patch);
            }
        }

        relationMapper.update(null, new LambdaUpdateWrapper<KnowledgeRelation>()
                .eq(KnowledgeRelation::getProjectId, projectId)
                .eq(KnowledgeRelation::getDeleted, 0L)
                .set(KnowledgeRelation::getDeleted, versionId));
        for (Map<String, Object> edge : edgesOf(snapshot)) {
            Long source = idMap.get(longValue(edge.get("sourceId")));
            Long targetId = idMap.get(longValue(edge.get("targetId")));
            if (source == null || targetId == null || source.equals(targetId)) {
                continue;
            }
            KnowledgeRelation relation = new KnowledgeRelation();
            relation.setProjectId(projectId);
            relation.setSourceKnowledgeId(source);
            relation.setTargetKnowledgeId(targetId);
            relation.setRelationType(truncate(stringValue(edge.get("relationType")), 32));
            relation.setLabel(truncate(stringValue(edge.get("label")), 255));
            relation.setSourceType("GRAPH_RESTORE");
            relation.setReviewStatus(REVIEW_APPROVED);
            relation.setCreatedBy(userId);
            relation.setUpdatedBy(userId);
            relationMapper.insert(relation);
        }
        auditService.record(userId, "GRAPH_VERSION_RESTORE", "PROJECT", projectId,
                Map.of("versionId", versionId, "versionNo", target.getVersionNo()));
        return backup;
    }

    private void updateNodeFromSnapshot(Long nodeId, Map<String, Object> node, Long userId) {
        KnowledgeItem patch = new KnowledgeItem();
        patch.setId(nodeId);
        patch.setTitle(truncate(stringValue(node.get("title")), 255));
        patch.setContent(stringValue(node.get("content")));
        patch.setKnowledgeType(stringValue(node.get("knowledgeType")));
        patch.setResearchField(stringValue(node.get("researchField")));
        patch.setTags(node.get("tags") == null ? null : JsonUtils.toJson(node.get("tags")));
        patch.setReviewStatus(REVIEW_APPROVED);
        patch.setUpdatedBy(userId);
        itemMapper.updateById(patch);
    }

    private int nextVersionNo(Long projectId) {
        KnowledgeGraphVersion latest = versionMapper.selectOne(
                new LambdaQueryWrapper<KnowledgeGraphVersion>()
                        .eq(KnowledgeGraphVersion::getProjectId, projectId)
                        .eq(KnowledgeGraphVersion::getDeleted, 0L)
                        .orderByDesc(KnowledgeGraphVersion::getVersionNo)
                        .last("LIMIT 1"));
        return latest == null || latest.getVersionNo() == null ? 1 : latest.getVersionNo() + 1;
    }

    private KnowledgeGraphVersion requireVersion(Long projectId, Long versionId) {
        KnowledgeGraphVersion row = versionMapper.selectById(versionId);
        if (row == null || (row.getDeleted() != null && row.getDeleted() != 0L)
                || !projectId.equals(row.getProjectId())) {
            throw new BusinessException(ResultCode.NOT_FOUND, "图谱版本不存在");
        }
        return row;
    }

    private Map<String, Object> buildSnapshot(Long projectId) {
        List<KnowledgeItem> items = itemMapper.selectList(new LambdaQueryWrapper<KnowledgeItem>()
                .eq(KnowledgeItem::getProjectId, projectId)
                .eq(KnowledgeItem::getDeleted, 0L)
                .eq(KnowledgeItem::getReviewStatus, REVIEW_APPROVED)
                .orderByAsc(KnowledgeItem::getId));
        List<KnowledgeRelation> relations = relationMapper.selectList(
                new LambdaQueryWrapper<KnowledgeRelation>()
                        .eq(KnowledgeRelation::getProjectId, projectId)
                        .eq(KnowledgeRelation::getDeleted, 0L)
                        .eq(KnowledgeRelation::getReviewStatus, REVIEW_APPROVED)
                        .orderByAsc(KnowledgeRelation::getId));
        List<Map<String, Object>> nodes = new ArrayList<>();
        for (KnowledgeItem item : items) {
            Map<String, Object> node = new LinkedHashMap<>();
            node.put("id", item.getId());
            node.put("title", item.getTitle());
            node.put("content", item.getContent());
            node.put("knowledgeType", item.getKnowledgeType());
            node.put("researchField", item.getResearchField());
            node.put("tags", JsonUtils.fromJson(item.getTags(), Object.class));
            nodes.add(node);
        }
        List<Map<String, Object>> edges = new ArrayList<>();
        for (KnowledgeRelation relation : relations) {
            Map<String, Object> edge = new LinkedHashMap<>();
            edge.put("sourceId", relation.getSourceKnowledgeId());
            edge.put("targetId", relation.getTargetKnowledgeId());
            edge.put("relationType", relation.getRelationType());
            edge.put("label", relation.getLabel());
            edges.add(edge);
        }
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("nodes", nodes);
        snapshot.put("edges", edges);
        return snapshot;
    }

    private Map<String, Object> parse(String json) {
        Map<?, ?> parsed = JsonUtils.fromJson(json, Map.class);
        if (parsed == null) {
            return Map.of();
        }
        Map<String, Object> result = new LinkedHashMap<>();
        parsed.forEach((key, value) -> result.put(String.valueOf(key), value));
        return result;
    }

    private List<Map<String, Object>> nodesOf(Map<String, Object> snapshot) {
        return mapsOf(snapshot.get("nodes"));
    }

    private List<Map<String, Object>> edgesOf(Map<String, Object> snapshot) {
        return mapsOf(snapshot.get("edges"));
    }

    private List<Map<String, Object>> mapsOf(Object value) {
        if (!(value instanceof List<?> list)) {
            return List.of();
        }
        List<Map<String, Object>> result = new ArrayList<>();
        for (Object element : list) {
            if (element instanceof Map<?, ?> map) {
                Map<String, Object> typed = new LinkedHashMap<>();
                map.forEach((key, item) -> typed.put(String.valueOf(key), item));
                result.add(typed);
            }
        }
        return result;
    }

    private Map<Long, Map<String, Object>> nodeMap(Map<String, Object> snapshot) {
        Map<Long, Map<String, Object>> result = new LinkedHashMap<>();
        for (Map<String, Object> node : nodesOf(snapshot)) {
            Long id = longValue(node.get("id"));
            if (id != null) {
                result.put(id, node);
            }
        }
        return result;
    }

    private Set<String> edgeKeys(Map<String, Object> snapshot) {
        Set<String> keys = new LinkedHashSet<>();
        edgesOf(snapshot).forEach(edge -> keys.add(edgeKey(edge)));
        return keys;
    }

    private String edgeKey(Map<String, Object> edge) {
        return longValue(edge.get("sourceId")) + "-" + longValue(edge.get("targetId")) + "-"
                + stringValue(edge.get("relationType"));
    }

    private GraphVersionEdgeItem toEdgeItem(Map<String, Object> edge) {
        return new GraphVersionEdgeItem(longValue(edge.get("sourceId")),
                longValue(edge.get("targetId")), stringValue(edge.get("relationType")),
                stringValue(edge.get("label")));
    }

    private String describeNode(Map<String, Object> node) {
        return stringValue(node.get("title")) + " / " + stringValue(node.get("knowledgeType"));
    }

    private GraphVersionResponse toResponse(KnowledgeGraphVersion row, Map<Long, String> names) {
        return new GraphVersionResponse(row.getId(), row.getProjectId(), row.getVersionNo(),
                row.getChangeNote(), row.getNodeCount(), row.getEdgeCount(), row.getCreatedBy(),
                names.getOrDefault(row.getCreatedBy(), "未知用户"), row.getCreatedAt());
    }

    private Map<Long, String> userNames(List<Long> userIds) {
        List<Long> ids = userIds.stream().filter(Objects::nonNull).distinct().toList();
        Map<Long, String> names = new HashMap<>();
        if (ids.isEmpty()) {
            return names;
        }
        userMapper.selectList(new LambdaQueryWrapper<SysUser>().in(SysUser::getId, ids))
                .forEach(user -> names.put(user.getId(), user.getDisplayName()));
        return names;
    }

    private Long longValue(Object value) {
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

    private String stringValue(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() > max ? value.substring(0, max) : value;
    }
}
