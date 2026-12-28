package com.researchos.agent.answer;

import com.researchos.agent.dto.ClaimView;
import com.researchos.agent.evidence.EvidenceBundle;
import com.researchos.agent.evidence.EvidenceItem;
import com.researchos.agent.task.AnswerPolicy;
import com.researchos.citation.CitationService.ModelCitation;
import com.researchos.retrieval.dto.RetrievalItem;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 回答校验：引用真实性与去重上限、quote 逐字匹配、FACT/HYPOTHESIS 策略控制、引用删除与断言降级联动。
 */
class AnswerValidatorTest {

    private final AnswerValidator validator = new AnswerValidator();
    private final AnswerPolicy qaPolicy = new AnswerPolicy(false, 3);
    private final AnswerPolicy explorationPolicy = new AnswerPolicy(true, 3);

    private static final String CHUNK_TEXT = "深度学习模型在图像分类任务上取得了显著提升。\n第二行内容";

    private EvidenceBundle bundle() {
        return new EvidenceBundle(
                List.of(new EvidenceItem(EvidenceItem.Kind.CHUNK, 9L, 3L, 9L, null, null, 5,
                                null, CHUNK_TEXT, 0.8, Map.of()),
                        new EvidenceItem(EvidenceItem.Kind.KNOWLEDGE, 12L, null, null, 12L, null,
                                null, "知识", "内容", 0.7, Map.of()),
                        new EvidenceItem(EvidenceItem.Kind.RELATION, 7L, 3L, null, null, 7L, 5,
                                "实体", "关系证据原文", 0.8, Map.of("description", "关系描述文本"))),
                Map.of("chunk", 1, "knowledge", 1, "relation", 1),
                Map.of(1, EvidenceItem.Kind.CHUNK, 2, EvidenceItem.Kind.KNOWLEDGE),
                false, false, false, List.of(), "ctx");
    }

    private RetrievalItem chunkItem() {
        return new RetrievalItem("CHUNK", 3L, 9L, null, 5, "2.1", null, null, CHUNK_TEXT,
                0.8, 0.7, 0.76);
    }

    private AnswerPayload payload(String answer, List<ClaimView> claims, List<ModelCitation> citations) {
        return new AnswerPayload(answer, claims, citations, 100);
    }

    private ModelCitation chunkCitation(long chunkId, String quote) {
        return new ModelCitation(chunkId, null, quote);
    }

    @Test
    void validCitationIsKeptWithWhitespaceNormalization() {
        // 引文跨行（空格代替换行）仍能逐字匹配：仅做确定性空白规范化
        String quote = "图像分类任务上取得了显著提升。 第二行内容";
        ValidatedAnswer result = validator.validate(
                payload("答案", List.of(), List.of(chunkCitation(9L, quote))),
                bundle(), List.of(chunkItem()), qaPolicy);

        assertThat(result.payload().citations()).hasSize(1);
        assertThat(result.issues()).isEmpty();
        assertThat(result.modified()).isFalse();
        assertThat(result.hasDroppedCitations()).isFalse();
    }

    @Test
    void invalidChunkIsDropped() {
        ValidatedAnswer result = validator.validate(
                payload("答案", List.of(), List.of(chunkCitation(999L, "原文"))),
                bundle(), List.of(chunkItem()), qaPolicy);

        assertThat(result.payload().citations()).isEmpty();
        assertThat(result.issues()).extracting(ValidationIssue::code)
                .contains("CIT_INVALID_CHUNK");
        assertThat(result.hasDroppedCitations()).isTrue();
    }

    @Test
    void quoteNotMatchingEvidenceIsDropped() {
        ValidatedAnswer result = validator.validate(
                payload("答案", List.of(), List.of(chunkCitation(9L, "被模型改写的片段"))),
                bundle(), List.of(chunkItem()), qaPolicy);

        assertThat(result.payload().citations()).isEmpty();
        assertThat(result.issues()).extracting(ValidationIssue::code)
                .contains("CIT_QUOTE_NOT_FOUND");
        assertThat(result.hasDroppedCitations()).isTrue();
    }

    @Test
    void emptyQuoteIsDropped() {
        ValidatedAnswer result = validator.validate(
                payload("答案", List.of(), List.of(chunkCitation(9L, "  "))),
                bundle(), List.of(chunkItem()), qaPolicy);

        assertThat(result.payload().citations()).isEmpty();
        assertThat(result.issues()).extracting(ValidationIssue::code)
                .contains("CIT_QUOTE_NOT_FOUND");
    }

    @Test
    void overlongQuoteIsDropped() {
        ValidatedAnswer result = validator.validate(
                payload("答案", List.of(), List.of(chunkCitation(9L, "长".repeat(201)))),
                bundle(), List.of(chunkItem()), qaPolicy);

        assertThat(result.payload().citations()).isEmpty();
        assertThat(result.issues()).extracting(ValidationIssue::code)
                .contains("CIT_QUOTE_TOO_LONG");
    }

    @Test
    void duplicateChunkCitationIsDropped() {
        ValidatedAnswer result = validator.validate(
                payload("答案", List.of(),
                        List.of(chunkCitation(9L, "深度学习模型"), chunkCitation(9L, "深度学习模型"))),
                bundle(), List.of(chunkItem()), qaPolicy);

        assertThat(result.payload().citations()).hasSize(1);
        assertThat(result.issues()).extracting(ValidationIssue::code).contains("CIT_DUP");
    }

    @Test
    void citationsBeyondPolicyLimitAreDropped() {
        String text = "原文片段内容";
        List<RetrievalItem> items = List.of(
                new RetrievalItem("CHUNK", 3L, 9L, null, 5, null, null, null, text, 0.8, 0.7, 0.76),
                new RetrievalItem("CHUNK", 3L, 10L, null, 6, null, null, null, text, 0.8, 0.7, 0.76),
                new RetrievalItem("CHUNK", 3L, 11L, null, 7, null, null, null, text, 0.8, 0.7, 0.76),
                new RetrievalItem("CHUNK", 3L, 12L, null, 8, null, null, null, text, 0.8, 0.7, 0.76));
        ValidatedAnswer result = validator.validate(
                payload("答案", List.of(), List.of(
                        chunkCitation(9L, "原文片段"), chunkCitation(10L, "原文片段"),
                        chunkCitation(11L, "原文片段"), chunkCitation(12L, "原文片段"))),
                bundle(), items, qaPolicy);

        assertThat(result.payload().citations()).hasSize(3);
        assertThat(result.issues()).extracting(ValidationIssue::code).contains("CIT_OVER_LIMIT");
        assertThat(result.hasDroppedCitations()).isTrue();
    }

    @Test
    void relationCitationMustBelongToEvidenceBundle() {
        ValidatedAnswer valid = validator.validate(
                payload("答案", List.of(), List.of(new ModelCitation(null, 7L, "关系证据原文"))),
                bundle(), List.of(chunkItem()), qaPolicy);
        assertThat(valid.payload().citations()).hasSize(1);
        assertThat(valid.issues()).isEmpty();

        ValidatedAnswer unknown = validator.validate(
                payload("答案", List.of(), List.of(new ModelCitation(null, 8L, "关系证据原文"))),
                bundle(), List.of(chunkItem()), qaPolicy);
        assertThat(unknown.payload().citations()).isEmpty();
        assertThat(unknown.issues()).extracting(ValidationIssue::code)
                .contains("CIT_INVALID_RELATION");
    }

    @Test
    void factsRequireOriginalChunkReference() {
        List<ClaimView> claims = List.of(
                new ClaimView("结论一", "FACT", List.of(2), false),
                new ClaimView("结论二", "FACT", List.of(1), false));
        ValidatedAnswer result = validator.validate(payload("答案", claims, List.of()),
                bundle(), List.of(chunkItem()), qaPolicy);

        assertThat(result.payload().claims().get(0).kind()).isEqualTo("SYNTHESIS");
        assertThat(result.payload().claims().get(0).downgraded()).isTrue();
        assertThat(result.payload().claims().get(1).kind()).isEqualTo("FACT");
        assertThat(result.payload().claims().get(1).downgraded()).isFalse();
        assertThat(result.issues()).extracting(ValidationIssue::code).contains("CLAIM_FACT_NO_CHUNK");
        assertThat(result.hasDowngradedClaims()).isTrue();
    }

    @Test
    void hypothesisIsControlledByPolicy() {
        List<ClaimView> claims = List.of(new ClaimView("可探索的新方向", "HYPOTHESIS", List.of(), false));

        ValidatedAnswer denied = validator.validate(payload("答案", claims, List.of()),
                bundle(), List.of(chunkItem()), qaPolicy);
        assertThat(denied.payload().claims().get(0).kind()).isEqualTo("SYNTHESIS");
        assertThat(denied.payload().claims().get(0).downgraded()).isTrue();
        assertThat(denied.issues()).extracting(ValidationIssue::code)
                .contains("CLAIM_HYPOTHESIS_NOT_ALLOWED");

        ValidatedAnswer allowed = validator.validate(payload("答案", claims, List.of()),
                bundle(), List.of(chunkItem()), explorationPolicy);
        assertThat(allowed.payload().claims().get(0).kind()).isEqualTo("HYPOTHESIS");
        assertThat(allowed.payload().claims().get(0).downgraded()).isFalse();
        assertThat(allowed.hasDowngradedClaims()).isFalse();
    }

    @Test
    void emptyAnswerIsReplaced() {
        ValidatedAnswer result = validator.validate(payload("", List.of(), List.of()),
                bundle(), List.of(chunkItem()), qaPolicy);

        assertThat(result.payload().answer()).isEqualTo(AnswerValidator.INSUFFICIENT_ANSWER);
        assertThat(result.issues()).extracting(ValidationIssue::code).contains("ANSWER_EMPTY");
        assertThat(result.modified()).isTrue();
    }

    @Test
    void overlongAnswerOnlyWarns() {
        String longAnswer = "字".repeat(801);
        ValidatedAnswer result = validator.validate(payload(longAnswer, List.of(), List.of()),
                bundle(), List.of(chunkItem()), qaPolicy);

        assertThat(result.payload().answer()).isEqualTo(longAnswer);
        assertThat(result.issues()).extracting(ValidationIssue::code).contains("ANSWER_TOO_LONG");
        assertThat(result.issues().get(0).severity()).isEqualTo(ValidationSeverity.WARN);
    }

    @Test
    void droppedCitationAndDependentClaimAreHandledTogether() {
        // 编造引用被删除的同时，依赖无效证据编号的 FACT 断言被降级
        ValidatedAnswer result = validator.validate(
                payload("答案",
                        List.of(new ClaimView("无依据结论", "FACT", List.of(2), false)),
                        List.of(chunkCitation(999L, "编造片段"))),
                bundle(), List.of(chunkItem()), qaPolicy);

        assertThat(result.payload().citations()).isEmpty();
        assertThat(result.payload().claims().get(0).kind()).isEqualTo("SYNTHESIS");
        assertThat(result.payload().claims().get(0).downgraded()).isTrue();
        assertThat(result.hasDroppedCitations()).isTrue();
        assertThat(result.hasDowngradedClaims()).isTrue();
        assertThat(result.modified()).isTrue();
    }

    @Test
    void quoteNormalizationIsDeterministicForCrlfFullWidthAndNbsp() {
        String rawText = "方法在\u3000图像分类\r\n任务上\u00A0取得了显著提升";
        RetrievalItem item = new RetrievalItem("CHUNK", 3L, 21L, null, 8, null, null, null,
                rawText, 0.8, 0.7, 0.76);
        String quote = " 方法在 图像分类 任务上 取得了显著提升 ";
        ValidatedAnswer result = validator.validate(
                payload("答案", List.of(), List.of(chunkCitation(21L, quote))),
                bundle(), List.of(item), qaPolicy);

        assertThat(result.payload().citations()).hasSize(1);
        assertThat(result.issues()).isEmpty();
    }

    @Test
    void hyphenatedLineBreakIsNotMergedInV1Normalization() {
        // PDF 断行连字符暂不做规范化（需真实 PDF 正反例校准后再决定），确定性规则下不匹配即丢弃
        String rawText = "a state-of-the-\nart method";
        RetrievalItem item = new RetrievalItem("CHUNK", 3L, 22L, null, 9, null, null, null,
                rawText, 0.8, 0.7, 0.76);
        ValidatedAnswer result = validator.validate(
                payload("答案", List.of(), List.of(chunkCitation(22L, "state-of-the-art method"))),
                bundle(), List.of(item), qaPolicy);

        assertThat(result.payload().citations()).isEmpty();
        assertThat(result.issues()).extracting(ValidationIssue::code)
                .contains("CIT_QUOTE_NOT_FOUND");
    }
}
