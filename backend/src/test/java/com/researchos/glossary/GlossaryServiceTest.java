package com.researchos.glossary;

import com.researchos.glossary.dto.GlossaryHitResponse;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 术语表纯规则单元测试：归一判重、文本命中、疑似缩写、重述问句与上下文块。
 * 这些规则不依赖数据库与模型，是离线模式下术语消歧仍可用的保证。
 */
class GlossaryServiceTest {

    @Test
    void normalizeShouldTrimCollapseSpaceAndLowercase() {
        assertThat(GlossaryService.normalize("  Retrieval   Augmented\nGeneration "))
                .isEqualTo("retrieval augmented generation");
        assertThat(GlossaryService.normalize(null)).isEmpty();
    }

    @Test
    void conflictTermShouldDetectDuplicateAndAliasCollision() {
        List<GlossaryTerm> existing = List.of(term(1L, "RAG", List.of("检索增强生成")),
                term(2L, "知识图谱", List.of()));

        assertThat(GlossaryService.conflictTerm(existing, null, List.of("rag"))).isEqualTo("RAG");
        assertThat(GlossaryService.conflictTerm(existing, null, List.of("检索增强生成")))
                .isEqualTo("RAG");
        // 编辑自身时不应与自己冲突
        assertThat(GlossaryService.conflictTerm(existing, 1L, List.of("RAG"))).isNull();
        assertThat(GlossaryService.conflictTerm(existing, null, List.of("新的术语"))).isNull();
    }

    @Test
    void matchTermsShouldHitAliasCaseInsensitively() {
        List<GlossaryTerm> terms = List.of(term(1L, "检索增强生成",
                List.of("RAG", "Retrieval-Augmented Generation")));

        List<GlossaryHitResponse> hits = GlossaryService.matchTerms(terms,
                "rag 在长文档问答里的作用是什么？");

        assertThat(hits).hasSize(1);
        assertThat(hits.get(0).term()).isEqualTo("检索增强生成");
        assertThat(hits.get(0).matchedText()).isEqualTo("rag");
        assertThat(GlossaryService.matchTerms(terms, "与术语无关的问题")).isEmpty();
    }

    @Test
    void detectAbbreviationsShouldSkipKnownTerms() {
        List<GlossaryHitResponse> hits = List.of(new GlossaryHitResponse(1L, "检索增强生成",
                "RAG", "检索增强生成", "CONFIRMED", List.of("RAG")));

        List<String> abbreviations = GlossaryService.detectAbbreviations(
                "RAG 与 LLM 结合的 PPT 方案", hits);

        assertThat(abbreviations).containsExactly("LLM", "PPT");
    }

    @Test
    void buildRestatedTextShouldAppendDefinitionOnce() {
        List<GlossaryHitResponse> hits = List.of(new GlossaryHitResponse(1L, "检索增强生成",
                "RAG", "先检索证据再生成回答的方法", "CONFIRMED", List.of("RAG")));

        String restated = GlossaryService.buildRestatedText("RAG 的优缺点，RAG 是否可靠？", hits);

        assertThat(restated).contains("RAG（先检索证据再生成回答的方法）");
        assertThat(countOccurrences(restated, "先检索证据再生成回答的方法")).isEqualTo(2);
        assertThat(restated).doesNotContain("（（");
    }

    @Test
    void buildContextBlockShouldListHitsAndAbbreviations() {
        List<GlossaryHitResponse> hits = List.of(new GlossaryHitResponse(1L, "检索增强生成",
                "RAG", "先检索证据再生成回答的方法", "CONFIRMED", List.of()));

        String block = GlossaryService.buildContextBlock(hits, List.of("LLM"));

        assertThat(block).contains("检索增强生成").contains("先检索证据再生成回答的方法")
                .contains("LLM");
    }

    private int countOccurrences(String text, String keyword) {
        int count = 0;
        int index = text.indexOf(keyword);
        while (index >= 0) {
            count++;
            index = text.indexOf(keyword, index + keyword.length());
        }
        return count;
    }

    private GlossaryTerm term(Long id, String name, List<String> aliases) {
        GlossaryTerm term = new GlossaryTerm();
        term.setId(id);
        term.setTerm(name);
        term.setAliases(aliases.isEmpty() ? null
                : com.researchos.common.util.JsonUtils.toJson(aliases));
        term.setDefinition("定义-" + name);
        term.setStatus("CONFIRMED");
        return term;
    }
}
