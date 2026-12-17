package com.researchos.knowledge;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 知识检索词元切分：英文词保留、中文按二元组切分、停用词剔除。
 */
class KnowledgeMatcherTest {

    @Test
    void tokenizeShouldKeepLatinTermsAndCjkBigrams() {
        List<String> tokens = KnowledgeMatcher.tokenize("Transformer 有哪些改进？");

        assertThat(tokens).contains("transformer", "改进");
        assertThat(tokens).doesNotContain("哪些");
    }

    @Test
    void tokenizeShouldReturnEmptyForBlankInput() {
        assertThat(KnowledgeMatcher.tokenize("  ")).isEmpty();
        assertThat(KnowledgeMatcher.tokenize(null)).isEmpty();
    }

    @Test
    void tokenizeShouldDropStopwordsOnly() {
        assertThat(KnowledgeMatcher.tokenize("哪些")).isEmpty();
    }

    @Test
    void tokenizeShouldDeduplicateAndLimitTokens() {
        List<String> tokens = KnowledgeMatcher.tokenize("BERT bert BERT");

        assertThat(tokens).containsExactly("bert");
    }
}
