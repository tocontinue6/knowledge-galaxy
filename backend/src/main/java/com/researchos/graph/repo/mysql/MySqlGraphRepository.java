package com.researchos.graph.repo.mysql;

import com.researchos.graph.GraphExplorationService;
import com.researchos.graph.KnowledgeGraphService;
import com.researchos.graph.dto.CrossPaperExploreResponse;
import com.researchos.graph.dto.GraphPathExploreResponse;
import com.researchos.graph.dto.GraphQuery;
import com.researchos.graph.dto.KnowledgeGraphResponse;
import com.researchos.graph.repo.GraphRepository;
import org.springframework.stereotype.Component;

/**
 * MySQL 图查询实现：直接复用现有 KnowledgeGraphService 与 GraphExplorationService，
 * 不重写任何查询逻辑，保证切换抽象后 MySQL 行为完全不变。
 */
@Component
public class MySqlGraphRepository implements GraphRepository {

    private final KnowledgeGraphService knowledgeGraphService;
    private final GraphExplorationService explorationService;

    public MySqlGraphRepository(KnowledgeGraphService knowledgeGraphService,
                                GraphExplorationService explorationService) {
        this.knowledgeGraphService = knowledgeGraphService;
        this.explorationService = explorationService;
    }

    @Override
    public KnowledgeGraphResponse loadView(Long projectId, Long userId, String roleCode, GraphQuery query) {
        return knowledgeGraphService.graph(projectId, userId, roleCode, query);
    }

    @Override
    public GraphPathExploreResponse paths(Long projectId, Long userId, String roleCode,
                                          Long sourceId, Long targetId, Integer maxDepth, Integer maxPaths) {
        return explorationService.paths(projectId, sourceId, targetId, maxDepth, maxPaths, userId, roleCode);
    }

    @Override
    public CrossPaperExploreResponse crossPaper(Long projectId, Long userId, String roleCode, Long knowledgeId) {
        return explorationService.crossPaper(projectId, knowledgeId, userId, roleCode);
    }
}
