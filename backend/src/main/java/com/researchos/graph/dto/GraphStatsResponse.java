package com.researchos.graph.dto;

/**
 * 图谱统计：节点与边的总数及待审核数量。
 */
public record GraphStatsResponse(
        int nodeCount,
        int approvedNodeCount,
        int pendingNodeCount,
        int edgeCount,
        int pendingEdgeCount
) {
}
