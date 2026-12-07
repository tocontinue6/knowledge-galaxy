package com.researchos.graph.dto;

import java.util.List;

/**
 * 知识图谱响应：同一份知识数据同时供关系网络与树状视图使用。
 */
public record KnowledgeGraphResponse(
        List<GraphNodeResponse> nodes,
        List<GraphEdgeResponse> edges,
        GraphStatsResponse stats
) {
}
