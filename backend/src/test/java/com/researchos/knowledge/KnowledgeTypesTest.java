package com.researchos.knowledge;

import com.researchos.graph.KnowledgeRelationTypes;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 实体类型、关系类型与证据类型注册表的归一化行为。
 */
class KnowledgeTypesTest {

    @Test
    void normalize_shouldKeepKnownTypeAndRejectUnknown() {
        assertThat(KnowledgeTypes.normalize("model", KnowledgeTypes.DEFAULT_NODE)).isEqualTo("MODEL");
        assertThat(KnowledgeTypes.normalize("", KnowledgeTypes.DEFAULT_NODE))
                .isEqualTo(KnowledgeTypes.DEFAULT_NODE);
        assertThat(KnowledgeTypes.normalize("UNKNOWN", KnowledgeTypes.DEFAULT_NODE))
                .isEqualTo(KnowledgeTypes.DEFAULT_NODE);
        assertThat(KnowledgeTypes.isValid("RESEARCH_CONCLUSION")).isTrue();
        assertThat(KnowledgeTypes.isValid("UNKNOWN")).isFalse();
    }

    @Test
    void normalizeExtraction_shouldMapLegacyDataAndOnlyAcceptPromptTypes() {
        assertThat(KnowledgeTypes.normalizeExtraction("DATA")).isEqualTo("DATASET");
        assertThat(KnowledgeTypes.normalizeExtraction("method")).isEqualTo("METHOD");
        // 统一数据底座支持，但当前抽取提示词不输出的类型，回落为 CONCEPT
        assertThat(KnowledgeTypes.normalizeExtraction("HYPOTHESIS"))
                .isEqualTo(KnowledgeTypes.DEFAULT_EXTRACTION);
        assertThat(KnowledgeTypes.normalizeExtraction(null)).isEqualTo(KnowledgeTypes.DEFAULT_EXTRACTION);
    }

    @Test
    void relationTypes_shouldSupportNewResearchSemantics() {
        assertThat(KnowledgeRelationTypes.isValid("CITES")).isTrue();
        assertThat(KnowledgeRelationTypes.isValid("REFUTES")).isTrue();
        assertThat(KnowledgeRelationTypes.normalize("improves", KnowledgeRelationTypes.DEFAULT))
                .isEqualTo("IMPROVES");
        assertThat(KnowledgeRelationTypes.normalize("unknown", KnowledgeRelationTypes.DEFAULT))
                .isEqualTo(KnowledgeRelationTypes.DEFAULT);
    }

    @Test
    void aiSuggestible_shouldRemainRestrictedToPromptTypes() {
        assertThat(KnowledgeRelationTypes.normalizeAiType("extends")).isEqualTo("EXTENDS");
        // CITES 属于统一底座支持、但不在 AI 推荐提示词允许范围内的关系
        assertThat(KnowledgeRelationTypes.normalizeAiType("CITES")).isNull();
        assertThat(KnowledgeRelationTypes.aiSuggestible()).doesNotContain("RELATED_TO", "CITES");
    }

    @Test
    void evidenceTypes_shouldNormalizeMentionEvidenceAndJudgment() {
        assertThat(KnowledgeEvidenceTypes.normalizeMention("usage")).isEqualTo("USAGE");
        assertThat(KnowledgeEvidenceTypes.normalizeEvidence("inferred")).isEqualTo("INFERRED");
        assertThat(KnowledgeEvidenceTypes.normalizeJudgment("EXPLICIT")).isEqualTo("EXPLICIT");
        assertThat(KnowledgeEvidenceTypes.normalizeMention("unknown")).isNull();
        assertThat(KnowledgeEvidenceTypes.normalizeEvidence("unknown")).isNull();
    }
}
