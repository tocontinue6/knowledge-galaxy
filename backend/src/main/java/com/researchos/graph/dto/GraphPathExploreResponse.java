package com.researchos.graph.dto;

import java.util.List;

/**
 * 关系路径探索结果：只遍历已审核关系，truncated 表示因深度、
 * 路径数量或搜索上限而截断。
 */
public record GraphPathExploreResponse(
        Long sourceId,
        Long targetId,
        int maxDepth,
        boolean truncated,
        List<GraphPathNodeResponse> nodes,
        List<GraphPathResponse> paths
) {
}
