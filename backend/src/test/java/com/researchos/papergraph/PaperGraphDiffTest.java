package com.researchos.papergraph;

import com.researchos.papergraph.PaperGraphDiff.Snapshot;
import com.researchos.papergraph.PaperGraphDiff.SnapshotEvidence;
import com.researchos.papergraph.PaperGraphDiff.SnapshotNode;
import com.researchos.papergraph.PaperGraphDiff.SnapshotRelation;
import com.researchos.papergraph.dto.PaperGraphDiffResponse;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 阶段 4 新草稿与正式图谱差异：AI 重新分析只呈现新增/删除/修改，不覆盖正式图谱。
 */
class PaperGraphDiffTest {

    @Test
    void diff_withoutFormal_shouldTreatAllDraftNodesAsAdded() {
        Snapshot draft = new Snapshot(List.of(
                node(1L, null, null, "PAPER", "论文", "总结", null),
                node(2L, 1L, "BACKGROUND", "BOARD", "研究背景", "板块", null)),
                List.of(), List.of());

        PaperGraphDiffResponse response = PaperGraphDiff.diff(Snapshot.empty(), draft, false, 9L, null);

        assertThat(response.hasFormal()).isFalse();
        assertThat(response.identical()).isFalse();
        assertThat(response.addedNodeCount()).isEqualTo(2);
        assertThat(response.removedNodeCount()).isZero();
    }

    @Test
    void diff_shouldReportAddedRemovedChangedNodesAndSemanticRelations() {
        Snapshot formal = new Snapshot(List.of(
                node(1L, null, null, "PAPER", "论文", "总结", null),
                node(2L, 1L, "BACKGROUND", "BOARD", "研究背景", "板块", null),
                node(3L, 1L, "METHOD", "BOARD", "研究方法", "板块", null),
                node(10L, 2L, "BACKGROUND", "PROBLEM", "问题A", "旧摘要", null),
                node(11L, 3L, "METHOD", "METHOD", "方法B", "方法摘要", null)),
                List.of(new SnapshotRelation(20L, 11L, 10L, "SEMANTIC", "SUPPORTS", "支撑",
                        "旧关系说明", "DIRECT", false)),
                List.of(new SnapshotEvidence(30L, 10L, null, "DIRECT", "PARAGRAPH", 2,
                        "2 背景", "问题A的旧原文证据", null, null, false),
                        new SnapshotEvidence(31L, null, 20L, "DIRECT", "PARAGRAPH", 3,
                        "3 方法", "方法B支撑问题A的旧证据", null, null, false)));

        Snapshot draft = new Snapshot(List.of(
                node(101L, null, null, "PAPER", "论文", "总结", null),
                node(102L, 101L, "BACKGROUND", "BOARD", "研究背景", "板块", null),
                node(103L, 101L, "METHOD", "BOARD", "研究方法", "板块", null),
                node(110L, 102L, "BACKGROUND", "PROBLEM", "问题A", "新摘要", null),
                node(111L, 103L, "METHOD", "METHOD", "方法C", "方法摘要", null)),
                List.of(new SnapshotRelation(201L, 110L, 111L, "SEMANTIC", "SUPPORTS", "支撑",
                        "新关系说明", "DIRECT", false)),
                List.of(new SnapshotEvidence(301L, 110L, null, "DIRECT", "PARAGRAPH", 2,
                        "2 背景", "问题A的新原文证据", null, null, false),
                        new SnapshotEvidence(302L, null, 201L, "DIRECT", "PARAGRAPH", 3,
                        "3 方法", "新证据", null, null, false)));

        PaperGraphDiffResponse response = PaperGraphDiff.diff(formal, draft, true, 8L, 5L);

        assertThat(response.identical()).isFalse();
        assertThat(response.changedNodes()).hasSize(1);
        assertThat(response.changedNodes().get(0).changes()).contains("摘要", "证据");
        assertThat(response.addedNodes()).hasSize(1);
        assertThat(response.addedNodes().get(0).title()).isEqualTo("方法C");
        assertThat(response.removedNodes()).hasSize(1);
        assertThat(response.removedNodes().get(0).title()).isEqualTo("方法B");
        // 关系端点从「方法B -> 问题A」变为「问题A -> 方法C」，旧关系被移除、新关系新增
        assertThat(response.addedRelations()).hasSize(1);
        assertThat(response.removedRelations()).hasSize(1);
    }

    @Test
    void diff_shouldMarkIdenticalWhenOnlyIdsDiffer() {
        Snapshot formal = new Snapshot(List.of(
                node(1L, null, null, "PAPER", "论文", "总结", null),
                node(2L, 1L, "BACKGROUND", "BOARD", "研究背景", "板块", null)),
                List.of(), List.of());
        Snapshot draft = new Snapshot(List.of(
                node(91L, null, null, "PAPER", "论文", "总结", null),
                node(92L, 91L, "BACKGROUND", "BOARD", "研究背景", "板块", null)),
                List.of(), List.of());

        PaperGraphDiffResponse response = PaperGraphDiff.diff(formal, draft, true, 7L, 3L);

        assertThat(response.identical()).isTrue();
    }

    private static SnapshotNode node(Long id, Long parentId, String board, String type,
                                     String title, String summary, String content) {
        return new SnapshotNode(id, parentId, board, type, title, summary,
                content == null ? title + "内容" : content, "AUTHOR_EXPLICIT", null, null, false, 0);
    }
}
