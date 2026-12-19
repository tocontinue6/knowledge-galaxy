package com.researchos.graph;

import com.researchos.knowledge.KnowledgeTypes;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 多图谱数据模型的核心约束：
 * 视图标识稳定、同一实体可复用多个视图、类型清单不遗漏。
 */
class GraphViewCatalogTest {

    @Test
    void parse_shouldAcceptStableKeysAndRejectUnknown() {
        assertThat(GraphViewType.parse("overview")).isEqualTo(GraphViewType.OVERVIEW);
        assertThat(GraphViewType.parse(" METHOD ")).isEqualTo(GraphViewType.METHOD);
        assertThat(GraphViewType.parse("unknown")).isNull();
        assertThat(GraphViewType.parse(null)).isNull();
    }

    @Test
    void overview_shouldContainAllRegisteredTypes() {
        assertThat(GraphViewCatalog.knowledgeTypes(GraphViewType.OVERVIEW))
                .containsExactlyInAnyOrderElementsOf(KnowledgeTypes.all());
        assertThat(GraphViewCatalog.relationTypes(GraphViewType.OVERVIEW))
                .containsExactlyInAnyOrderElementsOf(KnowledgeRelationTypes.readableTypes());
    }

    @Test
    void paper_shouldBeReusableAcrossFourProfessionalViews() {
        // 同一论文实体在文献、实验、方法、结论四个视图中共享同一个实体 ID
        assertThat(GraphViewCatalog.professionalViewsOfKnowledge("PAPER"))
                .containsExactlyInAnyOrder(GraphViewType.LITERATURE, GraphViewType.EXPERIMENT,
                        GraphViewType.METHOD, GraphViewType.CONCLUSION);
    }

    @Test
    void everyKnowledgeTypeExceptNote_shouldBelongToAtLeastOneProfessionalView() {
        for (String type : KnowledgeTypes.all()) {
            if ("NOTE".equals(type)) {
                assertThat(GraphViewCatalog.professionalViewsOfKnowledge(type)).isEmpty();
                continue;
            }
            assertThat(GraphViewCatalog.professionalViewsOfKnowledge(type))
                    .as("知识类型 %s 应至少归属一个专业视图", type)
                    .isNotEmpty();
        }
    }

    @Test
    void everyRelationType_shouldBelongToAtLeastOneProfessionalView() {
        for (String type : KnowledgeRelationTypes.readableTypes()) {
            assertThat(GraphViewCatalog.professionalViewsOfRelation(type))
                    .as("关系类型 %s 应至少归属一个专业视图", type)
                    .isNotEmpty();
        }
    }

    @Test
    void experimentView_shouldKeepFlowSemanticsAndExcludeEvidenceRelations() {
        assertThat(GraphViewCatalog.coversKnowledge(GraphViewType.EXPERIMENT, "DATASET")).isTrue();
        assertThat(GraphViewCatalog.coversRelation(GraphViewType.EXPERIMENT, "INPUT_TO")).isTrue();
        assertThat(GraphViewCatalog.coversRelation(GraphViewType.EXPERIMENT, "OUTPUTS")).isTrue();
        assertThat(GraphViewCatalog.coversRelation(GraphViewType.EXPERIMENT, "REFUTES")).isFalse();
    }

    @Test
    void conclusionView_shouldSeparateSupportAndRefute() {
        Set<String> relations = GraphViewCatalog.relationTypes(GraphViewType.CONCLUSION);
        assertThat(relations).contains("SUPPORTS", "REFUTES", "VERIFIES", "LIMITS");
        assertThat(relations).doesNotContain("CITES", "RESEARCHES");
    }
}
