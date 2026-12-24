package com.researchos.papergraph.mainline.dto;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 研究主线详情：当前生效版本（或最近一次生成状态）、节点、流程连接、证据引用，
 * 以及是否因正式图谱变更而可能过期、全部版本摘要。
 */
public record PaperMainlineDetailResponse(
        Long mainlineId,
        Long projectId,
        Long paperId,
        Integer versionNo,
        String status,
        Long sourceFormalId,
        Integer sourceFormalRevision,
        LocalDateTime sourceFormalUpdatedAt,
        Integer currentFormalRevision,
        boolean stale,
        String staleReason,
        String modelName,
        boolean editedByUser,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        Map<String, Object> validation,
        String errorMessage,
        int nodeCount,
        int edgeCount,
        int evidenceCount,
        List<NodeItem> nodes,
        List<EdgeItem> edges,
        List<EvidenceItem> evidence,
        List<PaperMainlineVersionItem> versions) {

    public record NodeItem(
            Long id,
            String stage,
            String title,
            String summary,
            String content,
            String methodMark,
            String methodMarkReason,
            Long originFormalNodeId,
            boolean needsConfirmation,
            int sortOrder) {
    }

    public record EdgeItem(
            Long id,
            Long sourceNodeId,
            Long targetNodeId,
            String edgeType,
            String label,
            String description,
            Long originFormalRelationId,
            boolean needsConfirmation,
            int sortOrder) {
    }

    public record EvidenceItem(
            Long id,
            Long nodeId,
            Long edgeId,
            Long formalEvidenceId,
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
