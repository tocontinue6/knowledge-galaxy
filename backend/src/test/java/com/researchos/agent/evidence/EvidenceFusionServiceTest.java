package com.researchos.agent.evidence;

import com.researchos.agent.task.EvidenceBudgetProfile;
import com.researchos.agent.task.TaskPolicy;
import com.researchos.agent.tool.ToolContext;
import com.researchos.knowledge.KnowledgeItem;
import com.researchos.retrieval.dto.RetrievalItem;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 证据融合：去重、四类计数、编号类型、充分性评估（含 PARTIAL 冲突）、预算截断与外部预算档案。
 */
class EvidenceFusionServiceTest {

    private final EvidenceProperties properties = new EvidenceProperties();
    private final EvidenceFusionService service = new EvidenceFusionService(properties, new EvidenceAssessor());

    @Test
    void shouldDedupeAndRenderFourKinds() {
        ToolContext context = context();
        context.setRetrievalItems(List.of(chunk(), chunk(), knowledge()));
        context.addEvidenceItems(List.of(relation(7L, 5L, 6L, "AUTHOR_DEFINED")));

        EvidenceBundle bundle = service.fuse(context);

        assertThat(bundle.count("chunk")).isEqualTo(1);
        assertThat(bundle.count("knowledge")).isEqualTo(1);
        assertThat(bundle.count("relation")).isEqualTo(1);
        assertThat(bundle.kindOf(1)).isEqualTo(EvidenceItem.Kind.CHUNK);
        assertThat(bundle.context()).contains("[1] 原文")
                .contains("[2] 知识")
                .contains("[R1] 关系")
                .contains("AUTHOR_DEFINED");
        assertThat(bundle.assessment().status()).isEqualTo(EvidenceStatus.SUFFICIENT);
        assertThat(bundle.assessment().assessmentVersion()).isEqualTo("v1");
        assertThat(bundle.assessment().citationAvailable()).isTrue();
    }

    @Test
    void shouldMarkInsufficientWithoutChunks() {
        ToolContext context = context();
        context.addKnowledgeItems(List.of(knowledgeItem()));

        EvidenceBundle bundle = service.fuse(context);

        assertThat(bundle.count("chunk")).isZero();
        assertThat(bundle.insufficient()).isTrue();
        assertThat(bundle.assessment().status()).isEqualTo(EvidenceStatus.INSUFFICIENT);
        assertThat(bundle.assessment().insufficientReasons())
                .contains(EvidenceAssessment.REASON_NO_ORIGINAL_CHUNK);
        assertThat(bundle.isEmpty()).isFalse();
    }

    @Test
    void shouldDetectBidirectionalConflictAndMarkPartial() {
        ToolContext context = context();
        context.setRetrievalItems(List.of(chunk()));
        context.addEvidenceItems(List.of(
                relation(7L, 5L, 6L, "EXTENDS"),
                relation(8L, 6L, 5L, "CONTRASTS")));

        EvidenceBundle bundle = service.fuse(context);

        assertThat(bundle.conflicts()).hasSize(1);
        assertThat(bundle.conflicts().get(0).pairKey()).isEqualTo("5:6");
        assertThat(bundle.assessment().status()).isEqualTo(EvidenceStatus.PARTIAL);
        assertThat(bundle.assessment().conflictDetected()).isTrue();
        assertThat(bundle.assessment().insufficientReasons())
                .contains(EvidenceAssessment.REASON_CONFLICT);
        assertThat(bundle.insufficient()).isFalse();
    }

    @Test
    void shouldTruncateWhenChunkBudgetExceeded() {
        properties.setChunkChars(10);
        properties.setTotalChars(100);
        ToolContext context = context();
        context.setRetrievalItems(List.of(chunk()));

        EvidenceBundle bundle = service.fuse(context);

        assertThat(bundle.count("chunk")).isZero();
        assertThat(bundle.truncated()).isTrue();
        assertThat(bundle.insufficient()).isTrue();
    }

    @Test
    void explicitProfileDrivesBudgetInsteadOfProperties() {
        EvidenceBudgetProfile tinyChunkProfile = new EvidenceBudgetProfile("QA", 6000, 10, 1800,
                1200, 600, 1, 0.02);
        ToolContext context = context();
        context.setRetrievalItems(List.of(chunk()));

        EvidenceBundle bundle = service.fuse(context, tinyChunkProfile, TaskPolicy.QA_DEFAULT);

        assertThat(bundle.count("chunk")).isZero();
        assertThat(bundle.truncated()).isTrue();
        assertThat(bundle.assessment().budgetTruncated()).isTrue();
    }

    @Test
    void projectDataQueryOverviewIsSufficientWithoutChunk() {
        ToolContext context = new ToolContext(1L, 10L, 20L, "USER", "项目里有多少篇文献？");
        context.setUserOverview("项目数据概览（当前项目）：文献 3 篇；已审核知识 2 条。");

        EvidenceBundle bundle = service.fuse(context);

        assertThat(bundle.count("chunk")).isZero();
        assertThat(bundle.assessment().status()).isEqualTo(EvidenceStatus.SUFFICIENT);
        assertThat(bundle.insufficient()).isFalse();
    }

    private ToolContext context() {
        return new ToolContext(1L, 10L, 20L, "USER", "问题");
    }

    private RetrievalItem chunk() {
        return new RetrievalItem("CHUNK", 3L, 9L, null, 5, "2.1", null, null,
                "原文内容足够长以触发预算判断", 0.8, 0.7, 0.76);
    }

    private RetrievalItem knowledge() {
        return new RetrievalItem("KNOWLEDGE", null, null, 12L, null, null, "METHOD",
                "知识标题", "知识内容", 0.5, 0.9, 0.7);
    }

    private KnowledgeItem knowledgeItem() {
        KnowledgeItem item = new KnowledgeItem();
        item.setId(12L);
        item.setProjectId(10L);
        item.setTitle("知识标题");
        item.setContent("知识内容");
        item.setKnowledgeType("METHOD");
        item.setDeleted(0L);
        return item;
    }

    private EvidenceItem relation(Long relationId, Long sourceId, Long targetId, String type) {
        Map<String, Object> meta = Map.of(
                "sourceId", sourceId, "targetId", targetId,
                "sourceTitle", "实体" + sourceId, "targetTitle", "实体" + targetId,
                "relationType", type, "label", "自定义", "description", "判断依据",
                "judgmentType", "EXPLICIT", "reviewStatus", "APPROVED");
        return new EvidenceItem(EvidenceItem.Kind.RELATION, relationId, 3L, 211L, null,
                relationId, 5, "实体" + sourceId, "证据文本", 0.8, meta);
    }
}
