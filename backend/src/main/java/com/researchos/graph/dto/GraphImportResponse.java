package com.researchos.graph.dto;

/**
 * 图谱导入结果。
 */
public record GraphImportResponse(int createdNodes, int reusedNodes, int createdEdges, int skippedEdges) {
}
