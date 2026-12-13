package com.researchos.graph.dto;

import java.util.List;
import java.util.Map;

/**
 * 知识图谱响应：同一份知识数据同时供关系网络与树状视图使用。
 * view 为当前视图标识；viewStats 为该视图的数据库统计（键与前端视图注册表一致）；
 * truncated 表示节点数超过查询上限被截断。
 */
public record KnowledgeGraphResponse(
        List<GraphNodeResponse> nodes,
        List<GraphEdgeResponse> edges,
        GraphStatsResponse stats,
        String view,
        Map<String, Long> viewStats,
        boolean truncated
) {
}
