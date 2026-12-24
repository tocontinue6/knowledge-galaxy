package com.researchos.papergraph.mainline.dto;

/**
 * 研究主线流程连接创建/编辑请求（编辑时字段为空表示保持原值）。
 */
public record PaperMainlineEdgeRequest(
        Long sourceNodeId,
        Long targetNodeId,
        String edgeType,
        String label,
        String description,
        Boolean needsConfirmation,
        Integer sortOrder,
        Long originFormalRelationId) {
}
