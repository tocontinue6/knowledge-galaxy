package com.researchos.papergraph.dto;

/**
 * 节点或关系证据的创建 / 编辑请求（编辑时字段为空表示保持原值）。
 */
public record PaperGraphEvidenceRequest(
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
        Boolean needsConfirmation) {
}
