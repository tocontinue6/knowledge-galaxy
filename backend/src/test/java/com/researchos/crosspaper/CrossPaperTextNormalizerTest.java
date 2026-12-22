package com.researchos.crosspaper;

import com.researchos.crosspaper.CrossPaperTextNormalizer.Standardized;
import com.researchos.crosspaper.CrossPaperTextNormalizer.VariantInfo;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 跨论文知识标准化规则单元测试：别名、类型约束与版本/变体识别 */
class CrossPaperTextNormalizerTest {

    @Test
    void supportedTypesOnlyCoverMethodAndTheory() {
        assertTrue(CrossPaperTextNormalizer.isSupportedType("MODEL"));
        assertTrue(CrossPaperTextNormalizer.isSupportedType("ALGORITHM"));
        assertTrue(CrossPaperTextNormalizer.isSupportedType("EXISTING_METHOD"));
        assertTrue(CrossPaperTextNormalizer.isSupportedType("THEORY"));
        assertTrue(CrossPaperTextNormalizer.isSupportedType("CONCEPT"));
        assertFalse(CrossPaperTextNormalizer.isSupportedType("EXPERIMENT"));
        assertFalse(CrossPaperTextNormalizer.isSupportedType("RESULT"));
        assertFalse(CrossPaperTextNormalizer.isSupportedType("BOARD"));
        assertFalse(CrossPaperTextNormalizer.isSupportedType(null));
    }

    @Test
    void categorySeparatesMethodAndTheory() {
        assertEquals(CrossPaperTextNormalizer.CATEGORY_METHOD,
                CrossPaperTextNormalizer.categoryOf("MODEL"));
        assertEquals(CrossPaperTextNormalizer.CATEGORY_METHOD,
                CrossPaperTextNormalizer.categoryOf("DATA_PROCESSING"));
        assertEquals(CrossPaperTextNormalizer.CATEGORY_THEORY,
                CrossPaperTextNormalizer.categoryOf("THEORY"));
        assertEquals(CrossPaperTextNormalizer.CATEGORY_THEORY,
                CrossPaperTextNormalizer.categoryOf("CONCEPT"));
    }

    @Test
    void extractsAbbreviationAliasFromParentheses() {
        Standardized standardized = CrossPaperTextNormalizer.standardizeName("检索增强生成（RAG）");
        assertEquals("检索增强生成", standardized.canonicalName());
        assertEquals("检索增强生成", standardized.key());
        assertTrue(standardized.aliases().contains("RAG"));
        assertFalse(standardized.aliases().contains("检索增强生成"));
    }

    @Test
    void detectsVersionSuffixForFamilyAndVariant() {
        VariantInfo resnet50 = CrossPaperTextNormalizer.parseVariant("ResNet-50");
        VariantInfo resnet18 = CrossPaperTextNormalizer.parseVariant("ResNet-18");
        assertTrue(resnet50.hasVariant());
        assertEquals("resnet", resnet50.baseKey());
        assertEquals("50", resnet50.variant());
        assertEquals(resnet50.baseKey(), resnet18.baseKey());
        assertNotEquals(resnet50.variant(), resnet18.variant());

        VariantInfo yolo = CrossPaperTextNormalizer.parseVariant("YOLOv5");
        assertEquals("yolo", yolo.baseKey());
        assertEquals("v5", yolo.variant());
    }

    @Test
    void similarityOnlyUsedForCandidateRecall() {
        double high = CrossPaperTextNormalizer.similarity("检索增强生成", "检索增强生成方法");
        double low = CrossPaperTextNormalizer.similarity("混合检索", "对比学习");
        assertTrue(high > 0.6d);
        assertTrue(low < high);
        assertFalse(CrossPaperTextNormalizer.matchesAnyKey("混合检索", java.util.Set.of("resnet50")));
    }
}
