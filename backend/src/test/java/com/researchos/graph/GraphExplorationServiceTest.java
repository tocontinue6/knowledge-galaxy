package com.researchos.graph;

import com.researchos.graph.dto.CrossPaperExploreResponse;
import com.researchos.graph.dto.CrossPaperGroupResponse;
import com.researchos.graph.dto.GraphPathExploreResponse;
import com.researchos.graph.mapper.KnowledgeRelationMapper;
import com.researchos.knowledge.KnowledgeItem;
import com.researchos.knowledge.KnowledgeSource;
import com.researchos.knowledge.mapper.KnowledgeItemMapper;
import com.researchos.knowledge.mapper.KnowledgeSourceMapper;
import com.researchos.literature.Paper;
import com.researchos.literature.ProjectPaper;
import com.researchos.literature.mapper.PaperMapper;
import com.researchos.literature.mapper.ProjectPaperMapper;
import com.researchos.project.ProjectAccessGuard;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * 跨图谱探索：路径与跨论文结果都必须来自当前项目的真实关系与来源证据。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class GraphExplorationServiceTest {

    @Mock
    private KnowledgeItemMapper itemMapper;
    @Mock
    private KnowledgeRelationMapper relationMapper;
    @Mock
    private KnowledgeSourceMapper sourceMapper;
    @Mock
    private ProjectPaperMapper projectPaperMapper;
    @Mock
    private PaperMapper paperMapper;
    @Mock
    private ProjectAccessGuard accessGuard;

    private GraphExplorationService service;

    @BeforeEach
    void setUp() {
        service = new GraphExplorationService(itemMapper, relationMapper, sourceMapper,
                projectPaperMapper, paperMapper, accessGuard);
    }

    @Test
    void shouldFindPathBetweenKnowledgeInSameProject() {
        stubProject();

        GraphPathExploreResponse result = service.paths(1L, 3L, 2L, 3, 5, 7L, "USER");

        assertThat(result.paths()).hasSize(1);
        assertThat(result.paths().get(0).nodeIds()).containsExactly(3L, 1L, 2L);
        assertThat(result.paths().get(0).edges()).extracting(edge -> edge.relationId())
                .containsExactly(11L, 10L);
        assertThat(result.paths().get(0).edges().get(0).paperTitle())
                .isEqualTo("论文 B");
        assertThat(result.paths().get(0).edges().get(1).paperTitle())
                .isEqualTo("论文 A");
        assertThat(result.nodes()).extracting(node -> node.id())
                .containsExactlyInAnyOrder(1L, 2L, 3L);
    }

    @Test
    void crossPaperShouldGroupByExplicitRelationAndFilterForeignPaper() {
        stubProject();

        CrossPaperExploreResponse result = service.crossPaper(1L, 1L, 7L, "USER");

        Map<String, CrossPaperGroupResponse> groups = result.groups().stream()
                .collect(Collectors.toMap(CrossPaperGroupResponse::key, group -> group));
        assertThat(groups).containsKeys("MENTION", "RELATED_METHOD", "SIMILAR_QUESTION",
                "CONTRAST", "SHARED_DATASET");
        assertThat(groups.get("MENTION").papers())
                .extracting(paper -> paper.paperId())
                .containsExactly(100L);
        assertThat(groups.get("RELATED_METHOD").papers())
                .extracting(paper -> paper.paperId())
                .contains(100L);
        assertThat(groups.get("SIMILAR_QUESTION").papers())
                .extracting(paper -> paper.paperId())
                .containsExactly(101L);
        assertThat(groups.get("CONTRAST").papers())
                .extracting(paper -> paper.paperId())
                .containsExactly(103L);
        assertThat(groups.get("SHARED_DATASET").papers())
                .extracting(paper -> paper.paperId())
                .containsExactly(102L);
        assertThat(result.scopeNote()).contains("语义相似检索未启用");
    }

    private void stubProject() {
        List<KnowledgeItem> items = List.of(
                item(1L, "METHOD"),
                item(2L, "ALGORITHM"),
                item(3L, "RESEARCH_PROBLEM"),
                item(4L, "DATASET"),
                item(5L, "FINDING"));
        List<KnowledgeRelation> relations = List.of(
                relation(10L, 1L, 2L, "IMPROVES", "APPROVED", 100L, "方法改进关系证据"),
                relation(11L, 3L, 1L, "RELATED_TO", "APPROVED", 101L, "问题关联证据"),
                relation(12L, 5L, 1L, "REFUTES", "APPROVED", 103L, "反驳证据"),
                relation(13L, 1L, 4L, "USES", "APPROVED", 102L, "数据集使用证据"),
                relation(14L, 1L, 2L, "EXTENDS", "PENDING", 100L, "待审核关系"));

        when(itemMapper.selectList(any())).thenReturn(items);
        when(itemMapper.selectById(1L)).thenReturn(items.get(0));
        when(itemMapper.selectById(2L)).thenReturn(items.get(1));
        when(itemMapper.selectById(3L)).thenReturn(items.get(2));
        when(relationMapper.selectList(any())).thenReturn(relations);
        when(sourceMapper.selectList(any())).thenReturn(List.of(
                source(1L, 100L, "实体 1 的原文证据"),
                source(1L, 999L, "不属于当前项目的论文"),
                source(2L, 100L, "实体 2 的原文证据"),
                source(3L, 101L, "实体 3 的原文证据"),
                source(4L, 102L, "实体 4 的原文证据"),
                source(5L, 103L, "实体 5 的原文证据")));
        when(projectPaperMapper.selectList(any())).thenReturn(List.of(
                link(100L), link(101L), link(102L), link(103L)));
        when(paperMapper.selectBatchIds(any())).thenReturn(List.of(
                paper(100L, "论文 A", 2024),
                paper(101L, "论文 B", 2023),
                paper(102L, "论文 C", 2022),
                paper(103L, "论文 D", 2021)));
    }

    private KnowledgeItem item(Long id, String type) {
        KnowledgeItem item = new KnowledgeItem();
        item.setId(id);
        item.setProjectId(1L);
        item.setTitle("实体 " + id);
        item.setKnowledgeType(type);
        item.setReviewStatus("APPROVED");
        item.setDeleted(0L);
        return item;
    }

    private KnowledgeRelation relation(Long id, Long sourceId, Long targetId, String type,
                                       String reviewStatus, Long paperId, String evidence) {
        KnowledgeRelation relation = new KnowledgeRelation();
        relation.setId(id);
        relation.setProjectId(1L);
        relation.setSourceKnowledgeId(sourceId);
        relation.setTargetKnowledgeId(targetId);
        relation.setRelationType(type);
        relation.setReviewStatus(reviewStatus);
        relation.setJudgmentType("EXPLICIT");
        relation.setPaperId(paperId);
        relation.setEvidenceText(evidence);
        relation.setEvidencePage(1);
        relation.setDeleted(0L);
        return relation;
    }

    private KnowledgeSource source(Long knowledgeId, Long paperId, String evidence) {
        KnowledgeSource source = new KnowledgeSource();
        source.setKnowledgeId(knowledgeId);
        source.setPaperId(paperId);
        source.setEvidenceText(evidence);
        source.setEvidenceType("EXPLICIT");
        source.setPageNumber(1);
        source.setDeleted(0L);
        return source;
    }

    private ProjectPaper link(Long paperId) {
        ProjectPaper link = new ProjectPaper();
        link.setProjectId(1L);
        link.setPaperId(paperId);
        link.setDeleted(0L);
        return link;
    }

    private Paper paper(Long id, String title, Integer year) {
        Paper paper = new Paper();
        paper.setId(id);
        paper.setTitle(title);
        paper.setPublicationYear(year);
        paper.setDeleted(0L);
        return paper;
    }
}
