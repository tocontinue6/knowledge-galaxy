package com.researchos.projectgraph.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.researchos.audit.AuditService;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.common.util.JsonUtils;
import com.researchos.project.ProjectAccessGuard;
import com.researchos.projectgraph.dto.ProjectGraphDtos;
import com.researchos.projectgraph.mapper.ProjectGraphMapper;
import com.researchos.projectgraph.mapper.ProjectGraphMergeCandidateMapper;
import com.researchos.projectgraph.mapper.ProjectGraphNodeMapper;
import com.researchos.projectgraph.mapper.ProjectGraphNodeSourceMapper;
import com.researchos.projectgraph.mapper.ProjectGraphRelationMapper;
import com.researchos.projectgraph.mapper.ProjectGraphRelationSourceMapper;
import com.researchos.projectgraph.mapper.ProjectGraphUpdateSuggestionMapper;
import com.researchos.projectgraph.mapper.ProjectGraphVersionMapper;
import com.researchos.projectgraph.model.ProjectGraph;
import com.researchos.projectgraph.model.ProjectGraphMergeCandidate;
import com.researchos.projectgraph.model.ProjectGraphNode;
import com.researchos.projectgraph.model.ProjectGraphNodeSource;
import com.researchos.projectgraph.model.ProjectGraphRelation;
import com.researchos.projectgraph.model.ProjectGraphRelationSource;
import com.researchos.projectgraph.model.ProjectGraphUpdateSuggestion;
import com.researchos.projectgraph.model.ProjectGraphVersion;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** 项目图谱草稿审核、实体合并候选、发布与版本恢复。 */
@Service
public class ProjectGraphReviewService {

    private static final Set<String> REVIEW_STATUSES = Set.of("PENDING", "CONFIRMED", "REJECTED");

    private final ProjectAccessGuard accessGuard;
    private final ProjectGraphQueryService queryService;
    private final ProjectGraphMapper graphMapper;
    private final ProjectGraphVersionMapper versionMapper;
    private final ProjectGraphNodeMapper nodeMapper;
    private final ProjectGraphNodeSourceMapper nodeSourceMapper;
    private final ProjectGraphRelationMapper relationMapper;
    private final ProjectGraphRelationSourceMapper relationSourceMapper;
    private final ProjectGraphMergeCandidateMapper mergeCandidateMapper;
    private final ProjectGraphUpdateSuggestionMapper suggestionMapper;
    private final ProjectGraphNeo4jWriter neo4jWriter;
    private final AuditService auditService;
    private final TransactionTemplate transactionTemplate;

    public ProjectGraphReviewService(ProjectAccessGuard accessGuard,
                                     ProjectGraphQueryService queryService,
                                     ProjectGraphMapper graphMapper,
                                     ProjectGraphVersionMapper versionMapper,
                                     ProjectGraphNodeMapper nodeMapper,
                                     ProjectGraphNodeSourceMapper nodeSourceMapper,
                                     ProjectGraphRelationMapper relationMapper,
                                     ProjectGraphRelationSourceMapper relationSourceMapper,
                                     ProjectGraphMergeCandidateMapper mergeCandidateMapper,
                                     ProjectGraphUpdateSuggestionMapper suggestionMapper,
                                     ProjectGraphNeo4jWriter neo4jWriter,
                                     AuditService auditService,
                                     PlatformTransactionManager transactionManager) {
        this.accessGuard = accessGuard;
        this.queryService = queryService;
        this.graphMapper = graphMapper;
        this.versionMapper = versionMapper;
        this.nodeMapper = nodeMapper;
        this.nodeSourceMapper = nodeSourceMapper;
        this.relationMapper = relationMapper;
        this.relationSourceMapper = relationSourceMapper;
        this.mergeCandidateMapper = mergeCandidateMapper;
        this.suggestionMapper = suggestionMapper;
        this.neo4jWriter = neo4jWriter;
        this.auditService = auditService;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    // ------------------------------------------------------------------ 草稿编辑

    public ProjectGraphDtos.NodeResponse updateNode(Long projectId, Long versionId, Long nodeId,
                                                    Long userId, String roleCode,
                                                    ProjectGraphDtos.NodeUpdateRequest request) {
        accessGuard.require(projectId, userId, roleCode);
        ProjectGraphVersion version = requireDraftVersion(projectId, versionId);
        ProjectGraphNode node = nodeMapper.selectById(nodeId);
        if (node == null || !versionId.equals(node.getVersionId())
                || (node.getDeleted() != null && node.getDeleted() != 0L)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "图谱节点不存在");
        }
        if (request.name() != null && !request.name().isBlank()) {
            node.setName(request.name().trim());
            node.setNormalizedName(normalize(request.name()));
        }
        if (request.nodeType() != null && !request.nodeType().isBlank()) {
            node.setNodeType(request.nodeType().trim().toUpperCase(Locale.ROOT));
        }
        if (request.aliases() != null) {
            node.setAliases(request.aliases().isEmpty() ? null : JsonUtils.toJson(request.aliases()));
        }
        if (request.description() != null) {
            node.setDescription(truncate(request.description(), 1000));
        }
        if (request.reviewStatus() != null) {
            node.setReviewStatus(validateReviewStatus(request.reviewStatus()));
        }
        node.setUpdatedBy(userId);
        nodeMapper.updateById(node);
        auditService.record(userId, "PROJECT_GRAPH_NODE_UPDATE", "PROJECT_GRAPH_VERSION", versionId,
                Map.of("nodeId", nodeId, "reviewStatus", node.getReviewStatus()));
        return toNodeResponse(node);
    }

    public ProjectGraphDtos.RelationResponse updateRelation(Long projectId, Long versionId, Long relationId,
                                                            Long userId, String roleCode,
                                                            ProjectGraphDtos.RelationUpdateRequest request) {
        accessGuard.require(projectId, userId, roleCode);
        requireDraftVersion(projectId, versionId);
        ProjectGraphRelation relation = relationMapper.selectById(relationId);
        if (relation == null || !versionId.equals(relation.getVersionId())
                || (relation.getDeleted() != null && relation.getDeleted() != 0L)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "图谱关系不存在");
        }
        if (request.description() != null) {
            relation.setDescription(truncate(request.description(), 1000));
        }
        if (request.reviewStatus() != null) {
            relation.setReviewStatus(validateReviewStatus(request.reviewStatus()));
        }
        relation.setUpdatedBy(userId);
        relationMapper.updateById(relation);
        auditService.record(userId, "PROJECT_GRAPH_RELATION_UPDATE", "PROJECT_GRAPH_VERSION", versionId,
                Map.of("relationId", relationId, "reviewStatus", relation.getReviewStatus()));
        return toRelationResponse(relation);
    }

    public List<ProjectGraphDtos.MergeCandidateResponse> mergeCandidates(Long projectId, Long versionId,
                                                                          Long userId, String roleCode) {
        accessGuard.require(projectId, userId, roleCode);
        queryService.requireVersion(projectId, versionId);
        return queryService.mergeCandidates(versionId);
    }

    public ProjectGraphDtos.MergeCandidateResponse acceptMerge(Long projectId, Long versionId,
                                                               Long candidateId, Long userId, String roleCode) {
        accessGuard.require(projectId, userId, roleCode);
        requireDraftVersion(projectId, versionId);
        ProjectGraphMergeCandidate candidate = requirePendingCandidate(versionId, candidateId);
        transactionTemplate.executeWithoutResult(status -> {
            ProjectGraphNode source = nodeMapper.selectById(candidate.getSourceNodeId());
            ProjectGraphNode target = nodeMapper.selectById(candidate.getTargetNodeId());
            if (source == null || target == null) {
                throw new BusinessException(ResultCode.NOT_FOUND, "合并候选节点不存在");
            }
            // 来源节点合并到目标节点
            for (ProjectGraphNodeSource src : nodeSourceMapper.selectList(
                    new LambdaQueryWrapper<ProjectGraphNodeSource>()
                            .eq(ProjectGraphNodeSource::getNodeId, source.getId()))) {
                ProjectGraphNodeSource patch = new ProjectGraphNodeSource();
                patch.setId(src.getId());
                patch.setNodeId(target.getId());
                nodeSourceMapper.updateById(patch);
            }
            Set<String> aliases = new LinkedHashSet<>();
            if (target.getAliases() != null) {
                List<?> raw = JsonUtils.fromJson(target.getAliases(), List.class);
                if (raw != null) {
                    raw.forEach(item -> aliases.add(String.valueOf(item)));
                }
            }
            aliases.add(source.getName());
            target.setAliases(JsonUtils.toJson(new ArrayList<>(aliases)));
            target.setUpdatedBy(userId);
            nodeMapper.updateById(target);
            for (ProjectGraphRelation relation : relationMapper.selectList(
                    new LambdaQueryWrapper<ProjectGraphRelation>()
                            .eq(ProjectGraphRelation::getVersionId, versionId)
                            .eq(ProjectGraphRelation::getDeleted, 0L))) {
                boolean changed = false;
                Long sourceId = relation.getSourceNodeId();
                Long targetId = relation.getTargetNodeId();
                if (source.getId().equals(sourceId)) {
                    sourceId = target.getId();
                    changed = true;
                }
                if (source.getId().equals(targetId)) {
                    targetId = target.getId();
                    changed = true;
                }
                if (changed && sourceId.equals(targetId)) {
                    relation.setDeleted(relation.getId());
                    relation.setUpdatedBy(userId);
                    relationMapper.updateById(relation);
                } else if (changed) {
                    relation.setSourceNodeId(sourceId);
                    relation.setTargetNodeId(targetId);
                    relation.setUpdatedBy(userId);
                    relationMapper.updateById(relation);
                }
            }
            ProjectGraphNode nodePatch = new ProjectGraphNode();
            nodePatch.setId(source.getId());
            nodePatch.setDeleted(source.getId());
            nodePatch.setReviewStatus("REJECTED");
            nodePatch.setUpdatedBy(userId);
            nodeMapper.updateById(nodePatch);
            candidate.setStatus("ACCEPTED");
            candidate.setReviewedBy(userId);
            candidate.setReviewedAt(LocalDateTime.now());
            mergeCandidateMapper.updateById(candidate);
        });
        auditService.record(userId, "PROJECT_GRAPH_MERGE_ACCEPT", "PROJECT_GRAPH_VERSION", versionId,
                Map.of("candidateId", candidateId, "sourceNodeId", candidate.getSourceNodeId(),
                        "targetNodeId", candidate.getTargetNodeId()));
        return candidateResponse(candidate);
    }

    public ProjectGraphDtos.MergeCandidateResponse rejectMerge(Long projectId, Long versionId,
                                                               Long candidateId, Long userId, String roleCode) {
        accessGuard.require(projectId, userId, roleCode);
        requireDraftVersion(projectId, versionId);
        ProjectGraphMergeCandidate candidate = requirePendingCandidate(versionId, candidateId);
        candidate.setStatus("REJECTED");
        candidate.setReviewedBy(userId);
        candidate.setReviewedAt(LocalDateTime.now());
        mergeCandidateMapper.updateById(candidate);
        auditService.record(userId, "PROJECT_GRAPH_MERGE_REJECT", "PROJECT_GRAPH_VERSION", versionId,
                Map.of("candidateId", candidateId));
        return candidateResponse(candidate);
    }

    // ------------------------------------------------------------------ 发布与恢复

    public ProjectGraphDtos.VersionResponse publish(Long projectId, Long versionId, Long userId, String roleCode) {
        accessGuard.require(projectId, userId, roleCode);
        ProjectGraphVersion version = requireDraftVersion(projectId, versionId);
        ProjectGraph graph = graphMapper.selectById(version.getGraphId());
        if (graph == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "项目图谱不存在");
        }
        List<ProjectGraphNode> nodes = activeNodes(versionId);
        List<ProjectGraphRelation> relations = activeRelations(versionId, nodes);
        if (nodes.isEmpty()) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "草稿图谱没有可用节点，无法发布");
        }
        syncNeo4jForPublish(version, graph, nodes, relations);
        LocalDateTime now = LocalDateTime.now();
        transactionTemplate.executeWithoutResult(status -> {
            if (graph.getCurrentPublishedVersionId() != null
                    && !graph.getCurrentPublishedVersionId().equals(versionId)) {
                ProjectGraphVersion old = new ProjectGraphVersion();
                old.setId(graph.getCurrentPublishedVersionId());
                old.setStatus("ARCHIVED");
                old.setUpdatedBy(userId);
                versionMapper.updateById(old);
            }
            ProjectGraphVersion patch = new ProjectGraphVersion();
            patch.setId(versionId);
            patch.setStatus("PUBLISHED");
            patch.setNodeCount(nodes.size());
            patch.setRelationCount(relations.size());
            patch.setPublishedBy(userId);
            patch.setPublishedAt(now);
            patch.setUpdatedBy(userId);
            patch.setErrorMessage(null);
            versionMapper.updateById(patch);
            ProjectGraph graphPatch = new ProjectGraph();
            graphPatch.setId(graph.getId());
            graphPatch.setCurrentPublishedVersionId(versionId);
            graphPatch.setStatus("PUBLISHED");
            graphPatch.setUpdateStatus("NO_UPDATE");
            if (versionId.equals(graph.getLatestDraftVersionId())) {
                graphPatch.setLatestDraftVersionId(null);
            }
            graphPatch.setUpdatedBy(userId);
            graphMapper.updateById(graphPatch);
            for (ProjectGraphUpdateSuggestion suggestion : suggestionMapper.selectList(
                    new LambdaQueryWrapper<ProjectGraphUpdateSuggestion>()
                            .eq(ProjectGraphUpdateSuggestion::getGraphId, graph.getId())
                            .eq(ProjectGraphUpdateSuggestion::getStatus, "UPDATE_AVAILABLE"))) {
                suggestion.setStatus("DISMISSED");
                suggestion.setUpdatedAt(now);
                suggestionMapper.updateById(suggestion);
            }
        });
        auditService.record(userId, "PROJECT_GRAPH_PUBLISH", "PROJECT_GRAPH_VERSION", versionId,
                Map.of("projectId", projectId, "nodes", nodes.size(), "relations", relations.size()));
        return queryService.toVersionResponse(versionMapper.selectById(versionId));
    }

    public ProjectGraphDtos.VersionResponse restore(Long projectId, Long versionId, Long userId, String roleCode) {
        accessGuard.require(projectId, userId, roleCode);
        ProjectGraphVersion target = queryService.requireVersion(projectId, versionId);
        if (!"PUBLISHED".equals(target.getStatus()) && !"ARCHIVED".equals(target.getStatus())) {
            throw new BusinessException(ResultCode.STATE_CONFLICT, "仅可恢复历史已发布版本");
        }
        ProjectGraph graph = graphMapper.selectById(target.getGraphId());
        if (graph == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "项目图谱不存在");
        }
        if (neo4jWriter.isAvailable()) {
            long[] counts = neo4jWriter.countVersion(versionId);
            int expectedNodes = target.getNodeCount() == null ? 0 : target.getNodeCount();
            int expectedRelations = target.getRelationCount() == null ? 0 : target.getRelationCount();
            if (counts[0] != expectedNodes || counts[1] != expectedRelations) {
                throw new BusinessException(ResultCode.STATE_CONFLICT, "历史版本图数据不完整，无法恢复");
            }
        }
        LocalDateTime now = LocalDateTime.now();
        transactionTemplate.executeWithoutResult(status -> {
            if (graph.getCurrentPublishedVersionId() != null
                    && !graph.getCurrentPublishedVersionId().equals(versionId)) {
                ProjectGraphVersion old = new ProjectGraphVersion();
                old.setId(graph.getCurrentPublishedVersionId());
                old.setStatus("ARCHIVED");
                old.setUpdatedBy(userId);
                versionMapper.updateById(old);
            }
            ProjectGraphVersion patch = new ProjectGraphVersion();
            patch.setId(versionId);
            patch.setStatus("PUBLISHED");
            patch.setUpdatedBy(userId);
            versionMapper.updateById(patch);
            ProjectGraph graphPatch = new ProjectGraph();
            graphPatch.setId(graph.getId());
            graphPatch.setCurrentPublishedVersionId(versionId);
            graphPatch.setStatus("PUBLISHED");
            graphPatch.setUpdateStatus("NO_UPDATE");
            graphPatch.setUpdatedBy(userId);
            graphMapper.updateById(graphPatch);
        });
        auditService.record(userId, "PROJECT_GRAPH_RESTORE", "PROJECT_GRAPH_VERSION", versionId,
                Map.of("projectId", projectId));
        return queryService.toVersionResponse(versionMapper.selectById(versionId));
    }

    // ------------------------------------------------------------------ 内部工具

    private ProjectGraphVersion requireDraftVersion(Long projectId, Long versionId) {
        ProjectGraphVersion version = queryService.requireVersion(projectId, versionId);
        if (!"DRAFT".equals(version.getStatus())) {
            throw new BusinessException(ResultCode.STATE_CONFLICT, "仅草稿版本允许该操作");
        }
        return version;
    }

    private ProjectGraphMergeCandidate requirePendingCandidate(Long versionId, Long candidateId) {
        ProjectGraphMergeCandidate candidate = mergeCandidateMapper.selectById(candidateId);
        if (candidate == null || !versionId.equals(candidate.getVersionId())) {
            throw new BusinessException(ResultCode.NOT_FOUND, "实体合并候选不存在");
        }
        if (!"PENDING".equals(candidate.getStatus())) {
            throw new BusinessException(ResultCode.STATE_CONFLICT, "该合并候选已处理");
        }
        return candidate;
    }

    private List<ProjectGraphNode> activeNodes(Long versionId) {
        return nodeMapper.selectList(new LambdaQueryWrapper<ProjectGraphNode>()
                .eq(ProjectGraphNode::getVersionId, versionId)
                .eq(ProjectGraphNode::getDeleted, 0L)
                .ne(ProjectGraphNode::getReviewStatus, "REJECTED")
                .orderByAsc(ProjectGraphNode::getId));
    }

    private List<ProjectGraphRelation> activeRelations(Long versionId, List<ProjectGraphNode> nodes) {
        Set<Long> nodeIds = new HashSet<>();
        nodes.forEach(n -> nodeIds.add(n.getId()));
        List<ProjectGraphRelation> result = new ArrayList<>();
        for (ProjectGraphRelation relation : relationMapper.selectList(
                new LambdaQueryWrapper<ProjectGraphRelation>()
                        .eq(ProjectGraphRelation::getVersionId, versionId)
                        .eq(ProjectGraphRelation::getDeleted, 0L)
                        .ne(ProjectGraphRelation::getReviewStatus, "REJECTED")
                        .orderByAsc(ProjectGraphRelation::getId))) {
            if (nodeIds.contains(relation.getSourceNodeId()) && nodeIds.contains(relation.getTargetNodeId())) {
                result.add(relation);
            }
        }
        return result;
    }

    private void syncNeo4jForPublish(ProjectGraphVersion version, ProjectGraph graph,
                                     List<ProjectGraphNode> nodes, List<ProjectGraphRelation> relations) {
        if (!neo4jWriter.isAvailable()) {
            return;
        }
        List<Map<String, Object>> nodePayload = new ArrayList<>();
        for (ProjectGraphNode node : nodes) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("mysqlId", node.getId());
            item.put("name", node.getName());
            item.put("nodeType", node.getNodeType());
            item.put("reviewStatus", node.getReviewStatus());
            nodePayload.add(item);
        }
        List<Map<String, Object>> relationPayload = new ArrayList<>();
        for (ProjectGraphRelation relation : relations) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("mysqlId", relation.getId());
            item.put("sourceId", relation.getSourceNodeId());
            item.put("targetId", relation.getTargetNodeId());
            item.put("relationType", relation.getRelationType());
            item.put("relationCategory", relation.getRelationCategory());
            item.put("sourceType", relation.getSourceType());
            item.put("confidence", relation.getConfidence() == null ? null : relation.getConfidence().doubleValue());
            relationPayload.add(item);
        }
        boolean written = neo4jWriter.replaceVersionSubgraph(version.getId(), graph.getId(),
                version.getProjectId(), nodePayload, relationPayload);
        if (written && !neo4jWriter.verifyCounts(version.getId(), nodePayload.size(), relationPayload.size())) {
            throw new BusinessException(ResultCode.INTERNAL_ERROR, "发布前 Neo4j 版本子图校验失败");
        }
    }

    private String validateReviewStatus(String raw) {
        String status = raw.trim().toUpperCase(Locale.ROOT);
        if (!REVIEW_STATUSES.contains(status)) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "不支持的审核状态：" + raw);
        }
        return status;
    }

    private ProjectGraphDtos.NodeResponse toNodeResponse(ProjectGraphNode node) {
        List<ProjectGraphDtos.NodeSourceResponse> sources = new ArrayList<>();
        for (ProjectGraphNodeSource source : nodeSourceMapper.selectList(
                new LambdaQueryWrapper<ProjectGraphNodeSource>().eq(ProjectGraphNodeSource::getNodeId, node.getId()))) {
            sources.add(new ProjectGraphDtos.NodeSourceResponse(source.getPaperId(), source.getSourceFormalNodeId()));
        }
        return new ProjectGraphDtos.NodeResponse(node.getId(), node.getNodeKey(), node.getName(),
                node.getNormalizedName(), parseList(node.getAliases()), node.getNodeType(),
                node.getDescription(), node.getConfidence(), node.getReviewStatus(), sources);
    }

    private ProjectGraphDtos.RelationResponse toRelationResponse(ProjectGraphRelation relation) {
        List<ProjectGraphDtos.RelationSourceResponse> sources = new ArrayList<>();
        for (ProjectGraphRelationSource source : relationSourceMapper.selectList(
                new LambdaQueryWrapper<ProjectGraphRelationSource>()
                        .eq(ProjectGraphRelationSource::getRelationId, relation.getId()))) {
            sources.add(new ProjectGraphDtos.RelationSourceResponse(source.getPaperId(),
                    source.getSourceFormalRelationId(), source.getEvidenceText(), source.getEvidenceNature(),
                    source.getConfidence()));
        }
        return new ProjectGraphDtos.RelationResponse(relation.getId(), relation.getRelationKey(),
                relation.getSourceNodeId(), relation.getTargetNodeId(), relation.getRelationType(),
                relation.getRelationCategory(), relation.getSourceType(), relation.getConfidence(),
                relation.getReviewStatus(), relation.getDescription(), sources);
    }

    private ProjectGraphDtos.MergeCandidateResponse candidateResponse(ProjectGraphMergeCandidate candidate) {
        Map<Long, String> names = new HashMap<>();
        for (ProjectGraphNode node : nodeMapper.selectList(new LambdaQueryWrapper<ProjectGraphNode>()
                .eq(ProjectGraphNode::getVersionId, candidate.getVersionId()))) {
            names.put(node.getId(), node.getName());
        }
        return new ProjectGraphDtos.MergeCandidateResponse(candidate.getId(), candidate.getVersionId(),
                candidate.getSourceNodeId(), names.get(candidate.getSourceNodeId()),
                candidate.getTargetNodeId(), names.get(candidate.getTargetNodeId()),
                candidate.getSimilarity(), candidate.getReason(), candidate.getStatus(),
                candidate.getCreatedAt());
    }

    private List<String> parseList(String json) {
        List<String> result = new ArrayList<>();
        if (json == null || json.isBlank()) {
            return result;
        }
        List<?> raw = JsonUtils.fromJson(json, List.class);
        if (raw != null) {
            raw.forEach(item -> result.add(String.valueOf(item)));
        }
        return result;
    }

    private String normalize(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.trim().toLowerCase(Locale.ROOT)
                .replaceAll("[\\s\\-_/\\\\（）()【】\\[\\]·.。,，:：;；\"'“”]+", "");
    }

    private String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() > max ? value.substring(0, max) : value;
    }
}
