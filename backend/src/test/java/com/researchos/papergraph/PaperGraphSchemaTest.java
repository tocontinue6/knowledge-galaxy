package com.researchos.papergraph;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 阶段 3 单篇论文图谱受控结构：四大板块固定、板块内知识类型受控、性质与证据类型集中归一。
 */
class PaperGraphSchemaTest {

    @Test
    void boards_shouldBeFixedToFourSectionsInOrder() {
        assertThat(PaperGraphSchema.boards())
                .extracting(PaperGraphSchema.BoardDefinition::code)
                .containsExactly("BACKGROUND", "METHOD", "EXPERIMENT", "LIMITATION");
        assertThat(PaperGraphSchema.boards())
                .extracting(PaperGraphSchema.BoardDefinition::label)
                .containsExactly("研究背景", "研究方法", "实验结果", "不足与局限");
    }

    @Test
    void knowledgeTypes_shouldBeScopedToBoardWithSafeFallback() {
        assertThat(PaperGraphSchema.normalizeKnowledgeType("METHOD", "MODEL")).isEqualTo("MODEL");
        assertThat(PaperGraphSchema.normalizeKnowledgeType("METHOD", "MODEL_MODULE"))
                .isEqualTo("MODEL_MODULE");
        assertThat(PaperGraphSchema.normalizeKnowledgeType("EXPERIMENT", "EXPERIMENT"))
                .isEqualTo("EXPERIMENT");
        assertThat(PaperGraphSchema.normalizeKnowledgeType("EXPERIMENT", "MODEL"))
                .isEqualTo("EXPERIMENT");
        assertThat(PaperGraphSchema.normalizeKnowledgeType("LIMITATION", "FUTURE_DIRECTION"))
                .isEqualTo("FUTURE_DIRECTION");
        assertThat(PaperGraphSchema.normalizeKnowledgeType("BACKGROUND", "unknown"))
                .isEqualTo("BACKGROUND");
        assertThat(PaperGraphSchema.isValidKnowledgeType("EXPERIMENT", "FINDING")).isTrue();
        assertThat(PaperGraphSchema.isValidKnowledgeType("BACKGROUND", "FINDING")).isFalse();
    }

    @Test
    void natureAndEvidenceFields_shouldNormalizeKnownValuesAndRejectUnknown() {
        assertThat(PaperGraphSchema.normalizeMethodNature("original")).isEqualTo("ORIGINAL");
        assertThat(PaperGraphSchema.normalizeMethodNature("改进")).isNull();
        assertThat(PaperGraphSchema.normalizeMethodNature("IMPROVED")).isEqualTo("IMPROVED");
        assertThat(PaperGraphSchema.normalizeMethodNature("ADOPTED")).isEqualTo("ADOPTED");
        assertThat(PaperGraphSchema.normalizeMethodNature("REFERENCED")).isEqualTo("REFERENCED");
        assertThat(PaperGraphSchema.normalizeClaimNature("AI_ANALYSIS", "AUTHOR_EXPLICIT"))
                .isEqualTo("AI_ANALYSIS");
        assertThat(PaperGraphSchema.normalizeClaimNature("EXPLICIT", "AI_ANALYSIS"))
                .isEqualTo("AUTHOR_EXPLICIT");
        assertThat(PaperGraphSchema.normalizeEvidenceNature("EXPLICIT")).isEqualTo("DIRECT");
        assertThat(PaperGraphSchema.normalizeEvidenceNature("reasoning")).isEqualTo("INFERRED");
        assertThat(PaperGraphSchema.normalizeSourceKind("table")).isEqualTo("TABLE");
        assertThat(PaperGraphSchema.normalizeSourceKind("Equation")).isEqualTo("FORMULA");
        assertThat(PaperGraphSchema.normalizeEvidenceLevel("待进一步验证")).isEqualTo("TO_VERIFY");
        assertThat(PaperGraphSchema.normalizeEvidenceLevel("有证据支持")).isEqualTo("SUPPORTED");
    }

    @Test
    void methodNature_shouldOnlyBeRequiredForMethodLikeTypes() {
        assertThat(PaperGraphSchema.requiresMethodNature("MODEL")).isTrue();
        assertThat(PaperGraphSchema.requiresMethodNature("MODEL_MODULE")).isTrue();
        assertThat(PaperGraphSchema.requiresMethodNature("ALGORITHM")).isTrue();
        assertThat(PaperGraphSchema.requiresMethodNature("DATA_PROCESSING")).isTrue();
        assertThat(PaperGraphSchema.requiresMethodNature("THEORY")).isFalse();
        assertThat(PaperGraphSchema.requiresMethodNature("EXPERIMENT")).isFalse();
    }
}
