package com.researchos.graph.dto;

/**
 * 关系路径上的节点摘要：只包含展示与定位所需字段。
 */
public record GraphPathNodeResponse(
        Long id,
        String title,
        String knowledgeType,
        String reviewStatus
) {
}
