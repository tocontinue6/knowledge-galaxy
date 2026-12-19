package com.researchos.graph;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 阶段 2 受控关系注册表：层级归属与六类语义关联集中定义，旧类型只读兼容。
 */
class KnowledgeRelationTypesTest {

    @Test
    void controlledDefinitions_shouldContainHierarchyAndSixSemanticRelations() {
        assertThat(KnowledgeRelationTypes.controlledDefinitions())
                .extracting(KnowledgeRelationTypes.Definition::label)
                .containsExactly("层级归属", "支撑", "使用", "验证", "支持", "改进", "比较");
        assertThat(KnowledgeRelationTypes.HIERARCHY.category())
                .isEqualTo(KnowledgeRelationTypes.Category.HIERARCHY);
        assertThat(KnowledgeRelationTypes.semanticDefinitions())
                .hasSize(6)
                .allMatch(definition -> definition.category() == KnowledgeRelationTypes.Category.SEMANTIC);
    }

    @Test
    void compares_shouldBeUndirectedWhileOtherSemanticsAreDirected() {
        assertThat(KnowledgeRelationTypes.semanticDefinitions())
                .filteredOn(definition -> !definition.directed())
                .extracting(KnowledgeRelationTypes.Definition::code)
                .containsExactly("COMPARES");
    }

    @Test
    void legacyTypes_shouldStayReadableButNeverWritableOrAiOutput() {
        assertThat(KnowledgeRelationTypes.isReadable("PART_OF")).isTrue();
        assertThat(KnowledgeRelationTypes.isReadable("RELATED_TO")).isTrue();
        assertThat(KnowledgeRelationTypes.normalizeSemantic("PART_OF")).isNull();
        assertThat(KnowledgeRelationTypes.normalizeAiType("RELATED_TO")).isNull();
        assertThat(KnowledgeRelationTypes.normalizeSemantic("verifies")).isEqualTo("VERIFIES");
        assertThat(KnowledgeRelationTypes.normalizeAiType("supports_conclusion"))
                .isEqualTo("SUPPORTS_CONCLUSION");
    }

    @Test
    void legacySupports_shouldUseLegacyLabelWhileControlledSupportsUsesNewLabel() {
        assertThat(KnowledgeRelationTypes.labelOf("SUPPORTS", KnowledgeRelationTypes.MODEL_LEGACY))
                .isEqualTo("支持");
        assertThat(KnowledgeRelationTypes.labelOf("SUPPORTS", KnowledgeRelationTypes.MODEL_CONTROLLED))
                .isEqualTo("支撑");
        assertThat(KnowledgeRelationTypes.kindOf("SUPPORTS", KnowledgeRelationTypes.MODEL_LEGACY))
                .isEqualTo("LEGACY");
        assertThat(KnowledgeRelationTypes.kindOf("SUPPORTS", KnowledgeRelationTypes.MODEL_CONTROLLED))
                .isEqualTo("SEMANTIC");
    }
}
