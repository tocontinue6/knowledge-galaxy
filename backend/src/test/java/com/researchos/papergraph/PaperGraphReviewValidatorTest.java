package com.researchos.papergraph;

import com.researchos.papergraph.PaperGraphDiff.Snapshot;
import com.researchos.papergraph.PaperGraphDiff.SnapshotEvidence;
import com.researchos.papergraph.PaperGraphDiff.SnapshotNode;
import com.researchos.papergraph.PaperGraphDiff.SnapshotRelation;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 阶段 4 整图审核校验：固定结构、证据约束、受控关系、作者陈述与 AI 分析区分。
 */
class PaperGraphReviewValidatorTest {

    @Test
    void validate_shouldPassForCompleteControlledGraph() {
        PaperGraphReviewValidator.Result result = PaperGraphReviewValidator.validate(validSnapshot());

        assertThat(result.valid()).isTrue();
        assertThat(result.errors()).isEmpty();
        assertThat(result.pendingConfirmationCount()).isZero();
    }

    @Test
    void validate_shouldRejectMissingFixedBoardAndMissingEvidence() {
        List<SnapshotNode> nodes = new ArrayList<>(validSnapshot().nodes());
        nodes.removeIf(node -> "METHOD".equals(node.board()) && "BOARD".equals(node.knowledgeType()));
        List<SnapshotEvidence> evidence = new ArrayList<>(validSnapshot().evidence());
        evidence.removeIf(item -> item.nodeId() != null && item.nodeId() == 10L);
        Snapshot broken = new Snapshot(nodes, validSnapshot().relations(), evidence);

        PaperGraphReviewValidator.Result result = PaperGraphReviewValidator.validate(broken);

        assertThat(result.valid()).isFalse();
        assertThat(result.errors()).anyMatch(error -> error.contains("缺少固定一级板块"));
        assertThat(result.errors()).anyMatch(error -> error.contains("缺少原文证据"));
    }

    @Test
    void validate_shouldRejectUncontrolledSemanticRelationAndMissingEvidence() {
        List<SnapshotRelation> relations = new ArrayList<>(validSnapshot().relations());
        relations.removeIf(relation -> "USES".equals(relation.relationType()));
        relations.add(new SnapshotRelation(900L, 11L, 12L, "SEMANTIC", "RELATED_TO",
                "相关", "旧关系类型", "DIRECT", false));
        Snapshot broken = new Snapshot(validSnapshot().nodes(), relations, validSnapshot().evidence());

        PaperGraphReviewValidator.Result result = PaperGraphReviewValidator.validate(broken);

        assertThat(result.valid()).isFalse();
        assertThat(result.errors()).anyMatch(error -> error.contains("不在受控六类范围内"));
    }

    @Test
    void validate_shouldSeparateAuthorLimitationAndAiAnalysisRequirements() {
        List<SnapshotNode> nodes = new ArrayList<>(validSnapshot().nodes());
        // 作者明确指出的局限改为 AI 分析但缺少证据程度与分析依据
        nodes.replaceAll(node -> node.id() == 13L
                ? new SnapshotNode(node.id(), node.parentId(), node.board(), node.knowledgeType(),
                node.title(), node.summary(), node.content(), "AI_ANALYSIS", null, null, false, 5)
                : node);
        Snapshot missingLevel = new Snapshot(nodes, validSnapshot().relations(), validSnapshot().evidence());
        PaperGraphReviewValidator.Result missing = PaperGraphReviewValidator.validate(missingLevel);
        assertThat(missing.valid()).isFalse();
        assertThat(missing.errors()).anyMatch(error -> error.contains("证据程度"));
        assertThat(missing.errors()).anyMatch(error -> error.contains("分析依据"));

        nodes.replaceAll(node -> node.id() == 13L
                ? new SnapshotNode(node.id(), node.parentId(), node.board(), node.knowledgeType(),
                node.title(), node.summary(), node.content(), "AI_ANALYSIS", null,
                "{\"evidenceLevel\":\"SUPPORTED\",\"analysisBasis\":\"基于实验范围推断\"}", false, 5)
                : node);
        Snapshot aiReady = new Snapshot(nodes, validSnapshot().relations(), validSnapshot().evidence());
        assertThat(PaperGraphReviewValidator.validate(aiReady).valid()).isTrue();
    }

    @Test
    void validate_shouldRequireMethodNatureAndRejectCycle() {
        List<SnapshotNode> nodes = new ArrayList<>(validSnapshot().nodes());
        nodes.replaceAll(node -> node.id() == 11L
                ? new SnapshotNode(node.id(), node.parentId(), node.board(), node.knowledgeType(),
                node.title(), node.summary(), node.content(), node.claimNature(), null,
                node.attributesJson(), false, 3)
                : node);
        Snapshot noNature = new Snapshot(nodes, validSnapshot().relations(), validSnapshot().evidence());
        assertThat(PaperGraphReviewValidator.validate(noNature).errors())
                .anyMatch(error -> error.contains("方法性质"));

        nodes.replaceAll(node -> node.id() == 10L
                ? new SnapshotNode(node.id(), 10L, node.board(), node.knowledgeType(), node.title(),
                node.summary(), node.content(), node.claimNature(), node.methodNature(),
                node.attributesJson(), false, 2)
                : node);
        Snapshot cycle = new Snapshot(nodes, validSnapshot().relations(), validSnapshot().evidence());
        assertThat(PaperGraphReviewValidator.validate(cycle).errors())
                .anyMatch(error -> error.contains("循环"));
    }

    static Snapshot validSnapshot() {
        List<SnapshotNode> nodes = new ArrayList<>();
        nodes.add(new SnapshotNode(1L, null, null, "PAPER", "测试论文", "摘要", "全文总结",
                "AUTHOR_EXPLICIT", null, "{\"paperId\":1}", false, 0));
        nodes.add(new SnapshotNode(2L, 1L, "BACKGROUND", "BOARD", "研究背景", "说明", "背景内容",
                "AUTHOR_EXPLICIT", null, null, false, 1));
        nodes.add(new SnapshotNode(3L, 1L, "METHOD", "BOARD", "研究方法", "说明", "方法内容",
                "AUTHOR_EXPLICIT", null, null, false, 2));
        nodes.add(new SnapshotNode(4L, 1L, "EXPERIMENT", "BOARD", "实验结果", "说明", "实验内容",
                "AUTHOR_EXPLICIT", null, null, false, 3));
        nodes.add(new SnapshotNode(5L, 1L, "LIMITATION", "BOARD", "不足与局限", "说明", "局限内容",
                "AUTHOR_EXPLICIT", null, null, false, 4));
        nodes.add(new SnapshotNode(10L, 2L, "BACKGROUND", "PROBLEM", "现有问题", "摘要", "问题内容",
                "AUTHOR_EXPLICIT", null, null, false, 5));
        nodes.add(new SnapshotNode(11L, 3L, "METHOD", "METHOD", "核心方法", "摘要", "方法细节",
                "AUTHOR_EXPLICIT", "ORIGINAL", "{\"steps\":[\"步骤一\"]}", false, 6));
        nodes.add(new SnapshotNode(12L, 4L, "EXPERIMENT", "EXPERIMENT", "性能对比实验", "摘要", "实验记录",
                "AUTHOR_EXPLICIT", null, "{\"metrics\":[\"Accuracy\"]}", false, 7));
        nodes.add(new SnapshotNode(13L, 5L, "LIMITATION", "LIMITATION", "作者指出的数据局限", "摘要",
                "局限内容", "AUTHOR_EXPLICIT", null, null, false, 8));

        List<SnapshotRelation> relations = new ArrayList<>();
        relations.add(hierarchy(101L, 1L, 2L));
        relations.add(hierarchy(102L, 1L, 3L));
        relations.add(hierarchy(103L, 1L, 4L));
        relations.add(hierarchy(104L, 1L, 5L));
        relations.add(hierarchy(105L, 2L, 10L));
        relations.add(hierarchy(106L, 3L, 11L));
        relations.add(hierarchy(107L, 4L, 12L));
        relations.add(hierarchy(108L, 5L, 13L));
        relations.add(new SnapshotRelation(201L, 11L, 12L, "SEMANTIC", "USES", "使用",
                "核心方法用于性能对比实验", "DIRECT", false));

        List<SnapshotEvidence> evidence = new ArrayList<>();
        evidence.add(nodeEvidence(301L, 10L, "现有方法在跨域场景下准确率明显下降。"));
        evidence.add(nodeEvidence(302L, 11L, "本文提出一种基于图注意力的核心方法。"));
        evidence.add(nodeEvidence(303L, 12L, "我们在三个公开数据集上开展了性能对比实验。"));
        evidence.add(nodeEvidence(304L, 13L, "受标注数据规模限制，本文方法在低资源场景下仍有局限。"));
        evidence.add(new SnapshotEvidence(305L, null, 201L, "DIRECT", "PARAGRAPH", 6,
                "3 实验", "核心方法在三个数据集上完成了性能对比实验。", null, null, false));
        return new Snapshot(nodes, relations, evidence);
    }

    private static SnapshotRelation hierarchy(Long id, Long source, Long target) {
        return new SnapshotRelation(id, source, target, "HIERARCHY", "HIERARCHY", "层级归属",
                "", null, false);
    }

    private static SnapshotEvidence nodeEvidence(Long id, Long nodeId, String text) {
        return new SnapshotEvidence(id, nodeId, null, "DIRECT", "PARAGRAPH", 2,
                "2 方法", text, null, null, false);
    }
}
