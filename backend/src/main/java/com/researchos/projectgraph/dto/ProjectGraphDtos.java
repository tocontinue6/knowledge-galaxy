package com.researchos.projectgraph.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/** 项目图谱接口请求/响应模型（集中定义，避免过多单字段文件）。 */
public final class ProjectGraphDtos {

    private ProjectGraphDtos() {
    }

    public record BuildRequest(String graphName, String researchTopic, String description,
                               String scopeType, List<Long> paperIds, String buildType) {
    }

    public record BuildResponse(Long graphId, Long versionId, Long taskId) {
    }

    public record VersionResponse(Long id, Long graphId, Long projectId, Integer versionNo,
                                  Long baseVersionId, String buildType, String status,
                                  Integer sourcePaperCount, Integer nodeCount, Integer relationCount,
                                  String errorMessage, String buildConfig,
                                  LocalDateTime createdAt, LocalDateTime publishedAt,
                                  Long publishedBy, List<Long> sourcePaperIds) {
    }

    public record NodeSourceResponse(Long paperId, Long sourceFormalNodeId) {
    }

    public record NodeResponse(Long id, String nodeKey, String name, String normalizedName,
                               List<String> aliases, String nodeType, String description,
                               BigDecimal confidence, String reviewStatus,
                               List<NodeSourceResponse> sources) {
    }

    public record RelationSourceResponse(Long paperId, Long sourceFormalRelationId,
                                         String evidenceText, String evidenceNature,
                                         BigDecimal confidence) {
    }

    public record RelationResponse(Long id, String relationKey, Long sourceNodeId,
                                   Long targetNodeId, String relationType, String relationCategory,
                                   String sourceType, BigDecimal confidence, String reviewStatus,
                                   String description, List<RelationSourceResponse> sources) {
    }

    public record MergeCandidateResponse(Long id, Long versionId, Long sourceNodeId,
                                         String sourceNodeName, Long targetNodeId,
                                         String targetNodeName, BigDecimal similarity,
                                         String reason, String status, LocalDateTime createdAt) {
    }

    public record VersionGraphResponse(Long versionId, Long graphId, String status,
                                       List<NodeResponse> nodes, List<RelationResponse> relations,
                                       List<MergeCandidateResponse> mergeCandidates) {
    }

    public record NodeUpdateRequest(String name, String nodeType, List<String> aliases,
                                    String description, String reviewStatus) {
    }

    public record RelationUpdateRequest(String description, String reviewStatus) {
    }

    public record NodeDiff(Long id, String nodeKey, String name, String nodeType, String reviewStatus) {
    }

    public record RelationDiff(Long id, String relationKey, String sourceName, String targetName,
                               String relationType, String reviewStatus) {
    }

    public record VersionCompareResponse(Long fromVersionId, Long toVersionId,
                                         List<NodeDiff> addedNodes, List<NodeDiff> removedNodes,
                                         List<NodeDiff> changedNodes,
                                         List<RelationDiff> addedRelations,
                                         List<RelationDiff> removedRelations,
                                         List<RelationDiff> changedRelations) {
    }

    public record PaperResponse(Long paperId, String title, String parseStatus,
                                String knowledgeStatus, Long formalId, Integer formalRevision,
                                boolean eligible, boolean inPublishedVersion) {
    }

    public record SummaryResponse(Long graphId, String name, String researchTopic,
                                  String description, String status, String updateStatus,
                                  VersionResponse publishedVersion, VersionResponse latestDraftVersion,
                                  UpdateSuggestionResponse updateSuggestion) {
    }

    public record UpdateSuggestionResponse(Long id, Long graphId, Long basedVersionId,
                                           List<Long> newPaperIds, Integer matchedEntityCount,
                                           Integer newEntityCount, Integer newRelationCount,
                                           String status, LocalDateTime createdAt,
                                           LocalDateTime updatedAt) {
    }
}
