package com.researchos.papergraph.mainline.dto;

/**
 * 研究主线节点创建/编辑请求（编辑时字段为空表示保持原值）。
 */
public record PaperMainlineNodeRequest(
        String stage,
        String title,
        String summary,
        String content,
        String methodMark,
        String methodMarkReason,
        Boolean needsConfirmation,
        Integer sortOrder,
        Long originFormalNodeId) {
}
