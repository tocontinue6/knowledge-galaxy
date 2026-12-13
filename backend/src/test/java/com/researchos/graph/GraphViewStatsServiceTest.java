package com.researchos.graph;

import com.researchos.knowledge.KnowledgeItem;
import com.researchos.knowledge.KnowledgeSource;
import com.researchos.knowledge.mapper.KnowledgeSourceMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/**
 * 视图统计口径：所有数字来自知识条目、关系与来源证据，不写死在前端。
 */
@ExtendWith(MockitoExtension.class)
class GraphViewStatsServiceTest {

    @Mock
    private KnowledgeSourceMapper sourceMapper;

    private GraphViewStatsService service;

    @BeforeEach
    void setUp() {
        service = new GraphViewStatsService(sourceMapper);
    }

    @Test
    void overview_shouldCountNodesEdgesPapersAndPending() {
        List<KnowledgeItem> items = List.of(
                item(1L, "METHOD", "APPROVED"),
                item(2L, "DATASET", "PENDING"),
                item(3L, "NOTE", "APPROVED"));
        List<KnowledgeRelation> relations = List.of(
                relation(11L, "EXTENDS", "APPROVED"),
                relation(12L, "RELATED_TO", "PENDING"));
        stubSources(source(1L, 5L), source(1L, 6L), source(2L, 5L));

        Map<String, Long> stats = service.stats(GraphViewType.OVERVIEW, items, relations);

        assertThat(stats)
                .containsEntry("nodeCount", 3L)
                .containsEntry("edgeCount", 1L)
                .containsEntry("paperCount", 2L)
                .containsEntry("pendingNodeCount", 1L)
                .containsEntry("pendingEdgeCount", 1L);
    }

    @Test
    void literature_shouldCountTopicsQuestionsAndPaperLinks() {
        List<KnowledgeItem> items = List.of(
                item(1L, "PAPER", "APPROVED"),
                item(2L, "RESEARCH_TOPIC", "APPROVED"),
                item(3L, "RESEARCH_PROBLEM", "APPROVED"),
                item(4L, "METHOD", "APPROVED"));
        stubSources(source(1L, 5L), source(2L, 5L), source(3L, 6L));

        Map<String, Long> stats = service.stats(GraphViewType.LITERATURE, items, List.of());

        assertThat(stats)
                .containsEntry("paperCount", 2L)
                .containsEntry("topicCount", 1L)
                .containsEntry("questionCount", 1L)
                .containsEntry("paperLinkCount", 3L);
    }

    @Test
    void experiment_shouldCountDatasetsModelsMetricsAndFlows() {
        List<KnowledgeItem> items = List.of(
                item(1L, "DATASET", "APPROVED"),
                item(2L, "EXPERIMENT_MODEL", "APPROVED"),
                item(3L, "EXPERIMENT_MODEL", "APPROVED"),
                item(4L, "METRIC", "APPROVED"),
                item(5L, "ALGORITHM", "APPROVED"));
        stubSources(source(1L, 5L), source(2L, 6L), source(4L, 6L));

        Map<String, Long> stats = service.stats(GraphViewType.EXPERIMENT, items, List.of());

        assertThat(stats)
                .containsEntry("datasetCount", 1L)
                .containsEntry("flowCount", 2L)
                .containsEntry("modelCount", 2L)
                .containsEntry("metricCount", 1L);
    }

    @Test
    void method_shouldCountAlgorithmsModelsTechniqueRelationsAndPapers() {
        List<KnowledgeItem> items = List.of(
                item(1L, "ALGORITHM", "APPROVED"),
                item(2L, "MODEL", "APPROVED"),
                item(3L, "MODEL", "APPROVED"),
                item(4L, "DATASET", "APPROVED"));
        List<KnowledgeRelation> relations = List.of(
                relation(21L, "IMPROVES", "APPROVED"),
                relation(22L, "EXTENDS", "APPROVED"),
                relation(23L, "USES", "APPROVED"),
                relation(24L, "IMPROVES", "PENDING"));
        stubSources(source(1L, 5L), source(2L, 6L));

        Map<String, Long> stats = service.stats(GraphViewType.METHOD, items, relations);

        assertThat(stats)
                .containsEntry("algorithmCount", 1L)
                .containsEntry("modelCount", 2L)
                .containsEntry("techniqueRelationCount", 2L)
                .containsEntry("paperCount", 2L);
    }

    @Test
    void conclusion_shouldCountConclusionsEvidenceSupportAndRebuttal() {
        List<KnowledgeItem> items = List.of(
                item(1L, "RESEARCH_CONCLUSION", "APPROVED"),
                item(2L, "FINDING", "APPROVED"),
                item(3L, "DATASET", "APPROVED"));
        List<KnowledgeRelation> relations = List.of(
                relation(31L, "SUPPORTS", "APPROVED"),
                relation(32L, "REFUTES", "APPROVED"),
                relation(33L, "SUPPORTS", "PENDING"),
                relation(34L, "USES", "APPROVED"));
        stubSources();
        when(sourceMapper.selectCount(Mockito.any())).thenReturn(4L);

        Map<String, Long> stats = service.stats(GraphViewType.CONCLUSION, items, relations);

        assertThat(stats)
                .containsEntry("conclusionCount", 2L)
                .containsEntry("evidenceCount", 4L)
                .containsEntry("supportCount", 1L)
                .containsEntry("rebuttalCount", 1L);
    }

    @Test
    void conclusion_shouldCountCrossTypeEvidenceRelationsWithOneConclusionEndpoint() {
        List<KnowledgeItem> items = List.of(
                item(2L, "FINDING", "APPROVED"),
                item(4L, "METHOD", "APPROVED"),
                item(5L, "DATASET", "APPROVED"));
        KnowledgeRelation supports = relation(41L, "SUPPORTS", "APPROVED");
        supports.setSourceKnowledgeId(4L);
        supports.setTargetKnowledgeId(2L);
        KnowledgeRelation refutes = relation(42L, "REFUTES", "APPROVED");
        refutes.setSourceKnowledgeId(5L);
        refutes.setTargetKnowledgeId(2L);
        // 两端都不在结论视图内的关系不参与统计
        KnowledgeRelation unrelated = relation(43L, "SUPPORTS", "APPROVED");
        unrelated.setSourceKnowledgeId(4L);
        unrelated.setTargetKnowledgeId(5L);
        // 证据端知识已删除时不能计入统计，避免与图谱展示不一致
        KnowledgeRelation dangling = relation(44L, "SUPPORTS", "APPROVED");
        dangling.setSourceKnowledgeId(6L);
        dangling.setTargetKnowledgeId(2L);
        stubSources();
        when(sourceMapper.selectCount(Mockito.any())).thenReturn(3L);

        Map<String, Long> stats = service.stats(
                GraphViewType.CONCLUSION, items, List.of(supports, refutes, unrelated, dangling));

        assertThat(stats)
                .containsEntry("conclusionCount", 1L)
                .containsEntry("supportCount", 1L)
                .containsEntry("rebuttalCount", 1L)
                .containsEntry("evidenceCount", 3L);
    }

    private void stubSources(KnowledgeSource... sources) {
        when(sourceMapper.selectList(Mockito.any())).thenReturn(List.of(sources));
    }

    private KnowledgeItem item(Long id, String knowledgeType, String reviewStatus) {
        KnowledgeItem item = new KnowledgeItem();
        item.setId(id);
        item.setKnowledgeType(knowledgeType);
        item.setReviewStatus(reviewStatus);
        return item;
    }

    private KnowledgeRelation relation(Long id, String relationType, String reviewStatus) {
        KnowledgeRelation relation = new KnowledgeRelation();
        relation.setId(id);
        relation.setSourceKnowledgeId(1L);
        relation.setTargetKnowledgeId(2L);
        relation.setRelationType(relationType);
        relation.setReviewStatus(reviewStatus);
        return relation;
    }

    private KnowledgeSource source(Long knowledgeId, Long paperId) {
        KnowledgeSource source = new KnowledgeSource();
        source.setKnowledgeId(knowledgeId);
        source.setPaperId(paperId);
        return source;
    }
}
