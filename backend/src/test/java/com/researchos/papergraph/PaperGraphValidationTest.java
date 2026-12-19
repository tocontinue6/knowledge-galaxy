package com.researchos.papergraph;

import com.researchos.papergraph.PaperGraphDraftModels.EvidenceDraft;
import com.researchos.papergraph.PaperGraphDraftModels.NodeDraft;
import com.researchos.papergraph.PaperGraphDraftModels.RelationDraft;
import com.researchos.papergraph.PaperGraphValidation.ChunkRef;
import com.researchos.papergraph.PaperGraphValidation.EvidenceMatch;
import com.researchos.papergraph.PaperGraphValidation.NodeDedupResult;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 阶段 3 证据与结构校验：证据必须命中真实分块/页码，单篇内去重与受控关系去重。
 */
class PaperGraphValidationTest {

    @Test
    void matchEvidence_shouldPreferChunkAndUseItsRealPageAndSection() {
        List<ChunkRef> chunks = List.of(
                new ChunkRef(11L, 3, "2 方法", "本文提出一种基于图注意力的模型，并在三个数据集上验证。"),
                new ChunkRef(12L, 4, "3 实验", "实验结果表明，该方法在准确率上优于基线。"));
        List<PaperGraphValidation.PageRef> pages = List.of(
                new PaperGraphValidation.PageRef(3, "本文提出一种基于图注意力的模型，并在三个数据集上验证。"));

        EvidenceMatch matched = PaperGraphValidation.matchEvidence(
                "本文提出一种基于图注意力的模型，并在三个数据集上验证。", chunks, pages);

        assertThat(matched).isNotNull();
        assertThat(matched.chunkId()).isEqualTo(11L);
        assertThat(matched.pageNumber()).isEqualTo(3);
        assertThat(matched.section()).isEqualTo("2 方法");
    }

    @Test
    void matchEvidence_shouldFallbackToPageAndRejectUnmatchedOrTooShortText() {
        List<ChunkRef> chunks = List.of(new ChunkRef(11L, 3, "2 方法", "本文提出一种模型。"));
        List<PaperGraphValidation.PageRef> pages = List.of(
                new PaperGraphValidation.PageRef(5, "5 结论 该方法仍存在跨领域泛化不足的问题。"));

        EvidenceMatch pageMatch = PaperGraphValidation.matchEvidence(
                "该方法仍存在跨领域泛化不足的问题", chunks, pages);
        assertThat(pageMatch).isNotNull();
        assertThat(pageMatch.chunkId()).isNull();
        assertThat(pageMatch.pageNumber()).isEqualTo(5);

        assertThat(PaperGraphValidation.matchEvidence("论文中并不存在的句子用于测试", chunks, pages)).isNull();
        assertThat(PaperGraphValidation.matchEvidence("太短", chunks, pages)).isNull();
    }

    @Test
    void dedupeNodes_shouldMergeSameTitleWithinBoardAndKeepAllEvidence() {
        NodeDraft first = node("m_1", "METHOD", "图注意力模型", "片段一证据文本");
        NodeDraft duplicate = node("m_2", "METHOD", " 图注意力模型 ", "片段二证据文本");
        NodeDraft otherBoard = node("e_1", "EXPERIMENT", "图注意力模型", "实验证据文本");

        NodeDedupResult result = PaperGraphValidation.dedupeNodes(List.of(first, duplicate, otherBoard));

        assertThat(result.nodes()).hasSize(2);
        assertThat(result.keyMapping()).containsEntry("m_2", "m_1");
        assertThat(result.nodes().get(0).evidence).hasSize(2);
    }

    @Test
    void dedupeRelations_shouldCollapseDuplicatesAndTreatCompareAsUndirected() {
        RelationDraft forward = relation("m_1", "m_2", "COMPARES", "证据一");
        RelationDraft backward = relation("m_2", "m_1", "COMPARES", "证据二");
        RelationDraft second = relation("m_1", "m_2", "USES", "证据三");

        List<RelationDraft> result = PaperGraphValidation.dedupeRelations(List.of(forward, backward, second));

        assertThat(result).hasSize(2);
        assertThat(result).extracting(relation -> relation.relationType)
                .containsExactly("COMPARES", "USES");
    }

    private NodeDraft node(String key, String board, String title, String evidenceText) {
        NodeDraft node = new NodeDraft();
        node.key = key;
        node.board = board;
        node.knowledgeType = "METHOD";
        node.title = title;
        node.summary = "摘要";
        node.content = "内容";
        EvidenceDraft evidence = new EvidenceDraft();
        evidence.evidenceNature = PaperGraphSchema.EVIDENCE_DIRECT;
        evidence.sourceKind = PaperGraphSchema.SOURCE_PARAGRAPH;
        evidence.evidenceText = evidenceText;
        node.evidence.add(evidence);
        return node;
    }

    private RelationDraft relation(String source, String target, String type, String evidenceText) {
        RelationDraft relation = new RelationDraft();
        relation.sourceKey = source;
        relation.targetKey = target;
        relation.relationType = type;
        relation.description = "关系说明";
        relation.evidenceNature = PaperGraphSchema.EVIDENCE_DIRECT;
        EvidenceDraft evidence = new EvidenceDraft();
        evidence.evidenceNature = PaperGraphSchema.EVIDENCE_DIRECT;
        evidence.sourceKind = PaperGraphSchema.SOURCE_PARAGRAPH;
        evidence.evidenceText = evidenceText;
        relation.evidence.add(evidence);
        return relation;
    }
}
