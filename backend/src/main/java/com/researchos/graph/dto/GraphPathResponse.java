package com.researchos.graph.dto;

import java.util.List;

/**
 * 一条可验证的关系路径：nodeIds 按遍历顺序排列，
 * edges 与相邻节点一一对应。
 */
public record GraphPathResponse(
        List<Long> nodeIds,
        int depth,
        List<GraphPathEdgeResponse> edges
) {
}
