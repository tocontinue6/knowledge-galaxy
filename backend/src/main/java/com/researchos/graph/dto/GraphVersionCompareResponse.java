package com.researchos.graph.dto;

import java.util.List;

/**
 * 图谱版本对比结果：新增/删除节点与关系，以及字段变化的节点。
 */
public record GraphVersionCompareResponse(
        GraphVersionResponse from,
        GraphVersionResponse to,
        List<GraphVersionNodeItem> addedNodes,
        List<GraphVersionNodeItem> removedNodes,
        List<GraphVersionNodeChange> changedNodes,
        List<GraphVersionEdgeItem> addedEdges,
        List<GraphVersionEdgeItem> removedEdges
) {
}
