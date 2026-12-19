package com.researchos.graph.router;

import com.researchos.graph.dto.CrossPaperExploreResponse;
import com.researchos.graph.dto.CrossPaperGroupResponse;
import com.researchos.graph.dto.CrossPaperItemResponse;
import com.researchos.graph.dto.CrossPaperMatchResponse;
import com.researchos.graph.dto.GraphEdgeResponse;
import com.researchos.graph.dto.GraphNodeResponse;
import com.researchos.graph.dto.GraphPathExploreResponse;
import com.researchos.graph.dto.GraphPathResponse;
import com.researchos.graph.dto.KnowledgeGraphResponse;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Shadow 对比差异计算：视图节点/边集合、路径序列与跨论文分组匹配。
 */
class GraphShadowComparerTest {

    @Test
    void viewDiffShouldCountMissingAndExtraNodesAndEdges() {
        KnowledgeGraphResponse base = view(List.of(node(1L), node(2L)), List.of(edge(10L)));
        assertThat(GraphShadowComparer.viewDiffCount(base, base)).isZero();

        KnowledgeGraphResponse missingNode = view(List.of(node(1L)), List.of(edge(10L)));
        assertThat(GraphShadowComparer.viewDiffCount(base, missingNode)).isEqualTo(1);

        KnowledgeGraphResponse extraEdge = view(List.of(node(1L), node(2L)), List.of(edge(10L), edge(11L)));
        assertThat(GraphShadowComparer.viewDiffCount(base, extraEdge)).isEqualTo(1);
    }

    @Test
    void pathDiffShouldCountDifferentPathsAndTruncatedMismatch() {
        GraphPathExploreResponse base = paths(false, List.of(path(1L, 2L)));
        assertThat(GraphShadowComparer.pathDiffCount(base, base)).isZero();

        GraphPathExploreResponse otherPath = paths(false, List.of(path(1L, 3L)));
        assertThat(GraphShadowComparer.pathDiffCount(base, otherPath)).isEqualTo(2);

        GraphPathExploreResponse truncated = paths(true, List.of(path(1L, 2L)));
        assertThat(GraphShadowComparer.pathDiffCount(base, truncated)).isEqualTo(1);
    }

    @Test
    void crossPaperDiffShouldCompareGroupsAndRelationMatches() {
        CrossPaperExploreResponse base = crossPaper(10L);
        assertThat(GraphShadowComparer.crossPaperDiffCount(base, base)).isZero();

        CrossPaperExploreResponse otherRelation = crossPaper(11L);
        assertThat(GraphShadowComparer.crossPaperDiffCount(base, otherRelation)).isEqualTo(2);
    }

    private KnowledgeGraphResponse view(List<GraphNodeResponse> nodes, List<GraphEdgeResponse> edges) {
        return new KnowledgeGraphResponse(nodes, edges, null, "overview", Map.of(), false);
    }

    private GraphNodeResponse node(Long id) {
        return new GraphNodeResponse(id, "节点" + id, "CONCEPT", "APPROVED", null, 0, 0, false);
    }

    private GraphEdgeResponse edge(Long id) {
        return new GraphEdgeResponse(id, 1L, 2L, "PART_OF", null, "MANUAL", "APPROVED",
                null, null, null, null, null, null, null, false);
    }

    private GraphPathExploreResponse paths(boolean truncated, List<GraphPathResponse> paths) {
        return new GraphPathExploreResponse(1L, 2L, 3, truncated, List.of(), paths);
    }

    private GraphPathResponse path(Long... nodeIds) {
        return new GraphPathResponse(List.of(nodeIds), nodeIds.length - 1, List.of());
    }

    private CrossPaperExploreResponse crossPaper(Long relationId) {
        CrossPaperMatchResponse match = new CrossPaperMatchResponse(20L, 30L, "实体", "METHOD",
                relationId, "SUPPORTS", "OUT", "EXPLICIT", "APPROVED", "证据", 1, null);
        CrossPaperItemResponse paper = new CrossPaperItemResponse(20L, "论文", 2024, List.of(match));
        CrossPaperGroupResponse group = new CrossPaperGroupResponse("SUPPORTS", "支持", "说明", List.of(paper));
        return new CrossPaperExploreResponse(30L, "实体", "METHOD", "说明", List.of(group));
    }
}
