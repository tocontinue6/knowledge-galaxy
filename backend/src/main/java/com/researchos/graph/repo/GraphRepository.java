package com.researchos.graph.repo;

import com.researchos.graph.dto.CrossPaperExploreResponse;
import com.researchos.graph.dto.GraphPathExploreResponse;
import com.researchos.graph.dto.GraphQuery;
import com.researchos.graph.dto.KnowledgeGraphResponse;

/**
 * 图查询统一抽象：MySQL 与 Neo4j 实现返回同一响应契约。
 * 权限校验与参数归一化由实现内部完成，调用方无需感知底层引擎。
 */
public interface GraphRepository {

    KnowledgeGraphResponse loadView(Long projectId, Long userId, String roleCode, GraphQuery query);

    GraphPathExploreResponse paths(Long projectId, Long userId, String roleCode,
                                   Long sourceId, Long targetId, Integer maxDepth, Integer maxPaths);

    CrossPaperExploreResponse crossPaper(Long projectId, Long userId, String roleCode, Long knowledgeId);
}
