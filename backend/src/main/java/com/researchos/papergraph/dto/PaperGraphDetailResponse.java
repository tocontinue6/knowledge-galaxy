package com.researchos.papergraph.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 单篇论文图谱草稿或正式图谱完整详情（节点、关系、证据与校验信息）。
 */
public record PaperGraphDetailResponse(
        String scope,
        Long projectId,
        Long paperId,
        Long draftId,
        Long formalId,
        String status,
        Integer revision,
        Long approvedDraftId,
        Long approvedBy,
        LocalDateTime approvedAt,
        String modelName,
        Boolean editedByUser,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        Map<String, Object> validation,
        int nodeCount,
        int relationCount,
        int evidenceCount,
        List<NodeItem> nodes,
        List<RelationItem> relations,
        List<EvidenceItem> evidence) {

    public record NodeItem(
            Long id,
            Long parentId,
            String board,
            String knowledgeType,
            String title,
            String summary,
            String content,
            String claimNature,
            String methodNature,
            Map<String, Object> attributes,
            BigDecimal confidence,
            boolean needsConfirmation,
            int sortOrder,
            Long originNodeId) {
    }

    public record RelationItem(
            Long id,
            Long sourceNodeId,
            Long targetNodeId,
            String relationKind,
            String relationType,
            String label,
            String description,
            String evidenceNature,
            BigDecimal confidence,
            boolean needsConfirmation) {
    }

    public record EvidenceItem(
            Long id,
            Long nodeId,
            Long relationId,
            String evidenceNature,
            String sourceKind,
            Long chunkId,
            Integer pageNumber,
            String section,
            String evidenceText,
            String reasoning,
            String evidenceLevel,
            boolean needsConfirmation) {
    }
}
