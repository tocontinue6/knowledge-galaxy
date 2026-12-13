package com.researchos.graph;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 关系路径搜索：只接受已审核关系，遵守深度与路径数量上限，并避免环路。
 */
class GraphPathFinderTest {

    @Test
    void shouldFindShortestApprovedPath() {
        List<KnowledgeRelation> relations = List.of(
                relation(1L, 10L, 20L, "RELATED_TO", "APPROVED"),
                relation(2L, 20L, 30L, "SUPPORTS", "APPROVED"),
                relation(3L, 10L, 40L, "RELATED_TO", "PENDING"));

        GraphPathFinder.Result result = GraphPathFinder.find(10L, 30L, relations, 3, 5);

        assertThat(result.paths()).hasSize(1);
        assertThat(result.paths().get(0).nodeIds()).containsExactly(10L, 20L, 30L);
        assertThat(result.paths().get(0).edges()).extracting(KnowledgeRelation::getId)
                .containsExactly(1L, 2L);
        assertThat(result.truncated()).isFalse();
    }

    @Test
    void shouldIgnorePendingRelations() {
        List<KnowledgeRelation> relations = List.of(
                relation(1L, 10L, 20L, "RELATED_TO", "PENDING"));

        GraphPathFinder.Result result = GraphPathFinder.find(10L, 20L, relations, 2, 5);

        assertThat(result.paths()).isEmpty();
    }

    @Test
    void shouldRespectMaxDepth() {
        List<KnowledgeRelation> relations = List.of(
                relation(1L, 10L, 20L, "RELATED_TO", "APPROVED"),
                relation(2L, 20L, 30L, "RELATED_TO", "APPROVED"),
                relation(3L, 30L, 40L, "RELATED_TO", "APPROVED"));

        GraphPathFinder.Result result = GraphPathFinder.find(10L, 40L, relations, 2, 5);

        assertThat(result.paths()).isEmpty();
        assertThat(result.truncated()).isTrue();
    }

    @Test
    void shouldLimitPathsAndMarkTruncated() {
        List<KnowledgeRelation> relations = List.of(
                relation(1L, 10L, 20L, "RELATED_TO", "APPROVED"),
                relation(2L, 10L, 21L, "RELATED_TO", "APPROVED"),
                relation(3L, 20L, 30L, "RELATED_TO", "APPROVED"),
                relation(4L, 21L, 30L, "RELATED_TO", "APPROVED"));

        GraphPathFinder.Result result = GraphPathFinder.find(10L, 30L, relations, 3, 1);

        assertThat(result.paths()).hasSize(1);
        assertThat(result.truncated()).isTrue();
    }

    @Test
    void shouldNotRevisitNodesInSamePath() {
        List<KnowledgeRelation> relations = List.of(
                relation(1L, 10L, 20L, "RELATED_TO", "APPROVED"),
                relation(2L, 20L, 30L, "RELATED_TO", "APPROVED"),
                relation(3L, 30L, 10L, "RELATED_TO", "APPROVED"));

        GraphPathFinder.Result result = GraphPathFinder.find(10L, 20L, relations, 4, 5);

        // 环上的另一条简单路径允许存在，但任何路径都不得重复经过同一节点
        assertThat(result.paths()).hasSize(2);
        assertThat(result.paths().get(0).nodeIds()).containsExactly(10L, 20L);
        assertThat(result.paths()).allSatisfy(path ->
                assertThat(path.nodeIds()).doesNotHaveDuplicates());
    }

    private KnowledgeRelation relation(Long id, Long sourceId, Long targetId,
                                       String relationType, String reviewStatus) {
        KnowledgeRelation relation = new KnowledgeRelation();
        relation.setId(id);
        relation.setSourceKnowledgeId(sourceId);
        relation.setTargetKnowledgeId(targetId);
        relation.setRelationType(relationType);
        relation.setReviewStatus(reviewStatus);
        return relation;
    }
}
