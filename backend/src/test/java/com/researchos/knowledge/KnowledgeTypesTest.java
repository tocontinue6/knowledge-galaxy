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
    void relationTypes_shouldOnlyAllowControlledSixSemanticsForNewWrites() {
        assertThat(KnowledgeRelationTypes.normalizeSemantic("supports")).isEqualTo("SUPPORTS");
        assertThat(KnowledgeRelationTypes.normalizeSemantic("SUPPORTS_CONCLUSION"))
                .isEqualTo("SUPPORTS_CONCLUSION");
        assertThat(KnowledgeRelationTypes.normalizeSemantic("EXTENDS")).isNull();
        assertThat(KnowledgeRelationTypes.normalizeSemantic("CITES")).isNull();
        assertThat(KnowledgeRelationTypes.normalizeSemantic(null)).isNull();
        assertThat(KnowledgeRelationTypes.normalizeAiType("uses")).isEqualTo("USES");
        assertThat(KnowledgeRelationTypes.normalizeAiType("RELATED_TO")).isNull();
        assertThat(KnowledgeRelationTypes.semanticCodes())
                .containsExactlyInAnyOrder("SUPPORTS", "USES", "VERIFIES",
                        "SUPPORTS_CONCLUSION", "IMPROVES", "COMPARES");
    }

    @Test
    void legacyRelationTypes_shouldRemainReadableWithoutBecomingWritable() {
        assertThat(KnowledgeRelationTypes.isReadable("PART_OF")).isTrue();
        assertThat(KnowledgeRelationTypes.isControlledSemantic("PART_OF")).isFalse();
        assertThat(KnowledgeRelationTypes.labelOf("PART_OF", KnowledgeRelationTypes.MODEL_LEGACY))
                .isEqualTo("属于");
        assertThat(KnowledgeRelationTypes.labelOf("SUPPORTS", KnowledgeRelationTypes.MODEL_CONTROLLED))
                .isEqualTo("支撑");
        assertThat(KnowledgeRelationTypes.labelOf("SUPPORTS", KnowledgeRelationTypes.MODEL_LEGACY))
                .isEqualTo("支持");
        assertThat(KnowledgeRelationTypes.kindOf("SUPPORTS", KnowledgeRelationTypes.MODEL_LEGACY))
                .isEqualTo("LEGACY");
        assertThat(KnowledgeRelationTypes.kindOf("SUPPORTS", KnowledgeRelationTypes.MODEL_CONTROLLED))
                .isEqualTo("SEMANTIC");
        assertThat(KnowledgeRelationTypes.kindOf("HIERARCHY", KnowledgeRelationTypes.MODEL_LEGACY))
                .isEqualTo("HIERARCHY");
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
