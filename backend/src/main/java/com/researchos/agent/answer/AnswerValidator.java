package com.researchos.agent.answer;

import com.researchos.agent.dto.ClaimView;
import com.researchos.agent.evidence.EvidenceBundle;
import com.researchos.agent.evidence.EvidenceItem;
import com.researchos.agent.task.AnswerPolicy;
import com.researchos.citation.CitationService.ModelCitation;
import com.researchos.retrieval.dto.RetrievalItem;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 回答校验器：AnswerParser 只做容错解析，本类统一裁决引用与断言。
 * 顺序：先校验引用（对象存在、quote 逐字匹配、去重、数量上限），再校验断言（FACT 必须有原文分块依据、
 * HYPOTHESIS 受 AnswerPolicy 控制）；引用删除后同一批重新裁决依赖证据编号的断言，不允许"删了引用仍保留 FACT"。
 * 说明：引用对象只接受本次召回的检索项（chunk）或本次证据包内的关系；paperId/页码由服务端按分块归属推导，
 * 最终落库时 CitationService 还会按项目权限、分块存在性与原文子串再校验一次。
 */
@Component
public class AnswerValidator {

    public static final String INSUFFICIENT_ANSWER = "项目资料不足，暂时无法基于项目资料回答这个问题。";
    public static final int MAX_QUOTE_CHARS = 200;
    public static final int MAX_ANSWER_CHARS = 800;

    private static final Set<String> CLAIM_KINDS =
            Set.of("FACT", "SYNTHESIS", "INFERENCE", "HYPOTHESIS");

    public ValidatedAnswer validate(AnswerPayload payload, EvidenceBundle bundle,
                                    List<RetrievalItem> items, AnswerPolicy policy) {
        AnswerPolicy effectivePolicy = policy == null
                ? new AnswerPolicy(false, AnswerPolicy.CURRENT_MAX_CITATIONS) : policy;
        List<ValidationIssue> issues = new ArrayList<>();
        List<ModelCitation> sourceCitations = payload.citations();
        List<ModelCitation> keptCitations = validateCitations(sourceCitations, bundle, items,
                effectivePolicy, issues);
        boolean hasDroppedCitations = keptCitations.size() < sourceCitations.size();

        List<ClaimView> keptClaims = new ArrayList<>();
        boolean hasDowngradedClaims = false;
        int claimIndex = 0;
        for (ClaimView claim : payload.claims()) {
            if (claim == null) {
                continue;
            }
            String kind = normalizeKind(claim.kind());
            boolean downgraded = claim.downgraded();
            if ("HYPOTHESIS".equals(kind) && !effectivePolicy.allowHypothesis()) {
                kind = "SYNTHESIS";
                downgraded = true;
                hasDowngradedClaims = true;
                issues.add(new ValidationIssue("CLAIM_HYPOTHESIS_NOT_ALLOWED",
                        ValidationSeverity.DOWNGRADE, "claims[" + claimIndex + "]",
                        "当前任务策略不允许假设型断言，已降级为归纳"));
            }
            if ("FACT".equals(kind) && !hasChunkRef(claim.evidenceRefs(), bundle)) {
                kind = "SYNTHESIS";
                downgraded = true;
                hasDowngradedClaims = true;
                issues.add(new ValidationIssue("CLAIM_FACT_NO_CHUNK",
                        ValidationSeverity.DOWNGRADE, "claims[" + claimIndex + "]",
                        "原文事实缺少分块证据编号，已降级为归纳"));
            }
            keptClaims.add(new ClaimView(claim.text(), kind, claim.evidenceRefs(), downgraded));
            claimIndex++;
        }

        String answer = payload.answer() == null ? "" : payload.answer().trim();
        boolean droppedSomething = hasDroppedCitations;
        if (answer.isEmpty()) {
            answer = INSUFFICIENT_ANSWER;
            droppedSomething = true;
            issues.add(new ValidationIssue("ANSWER_EMPTY", ValidationSeverity.DROP, "answer",
                    "模型回答为空，已替换为证据不足说明"));
        } else if (answer.length() > MAX_ANSWER_CHARS) {
            issues.add(new ValidationIssue("ANSWER_TOO_LONG", ValidationSeverity.WARN, "answer",
                    "回答超过 " + MAX_ANSWER_CHARS + " 字，仅告警不截断"));
        }

        AnswerPayload validated = new AnswerPayload(answer, keptClaims, keptCitations,
                payload.promptChars());
        boolean modified = droppedSomething || hasDowngradedClaims
                || keptCitations.size() != sourceCitations.size()
                || !answer.equals(payload.answer() == null ? "" : payload.answer().trim());
        return new ValidatedAnswer(validated, issues, modified, hasDroppedCitations,
                hasDowngradedClaims);
    }

    /** 引用校验：对象存在、quote 逐字匹配（确定性规范化）、去重与上限 */
    private List<ModelCitation> validateCitations(List<ModelCitation> citations, EvidenceBundle bundle,
                                                  List<RetrievalItem> items, AnswerPolicy policy,
                                                  List<ValidationIssue> issues) {
        List<ModelCitation> kept = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        int index = 0;
        for (ModelCitation citation : citations) {
            String target = "citations[" + index + "]";
            index++;
            if (citation == null) {
                continue;
            }
            if (citation.chunkId() != null) {
                RetrievalItem item = findChunkItem(items, citation.chunkId());
                if (item == null) {
                    issues.add(new ValidationIssue("CIT_INVALID_CHUNK", ValidationSeverity.DROP,
                            target, "引用的分块不属于本次召回证据"));
                    continue;
                }
                String quote = citation.quote() == null ? "" : citation.quote().trim();
                if (quote.isEmpty()) {
                    issues.add(new ValidationIssue("CIT_QUOTE_NOT_FOUND", ValidationSeverity.DROP,
                            target, "引用缺少可校验的原文片段"));
                    continue;
                }
                if (quote.length() > MAX_QUOTE_CHARS) {
                    issues.add(new ValidationIssue("CIT_QUOTE_TOO_LONG", ValidationSeverity.DROP,
                            target, "引用原文片段超过 " + MAX_QUOTE_CHARS + " 字"));
                    continue;
                }
                if (!QuoteNormalizer.normalize(item.text())
                        .contains(QuoteNormalizer.normalize(quote))) {
                    issues.add(new ValidationIssue("CIT_QUOTE_NOT_FOUND", ValidationSeverity.DROP,
                            target, "引用片段与证据原文不匹配"));
                    continue;
                }
                if (!seen.add("CHUNK:" + citation.chunkId())) {
                    issues.add(new ValidationIssue("CIT_DUP", ValidationSeverity.DROP, target,
                            "同一分块重复引用"));
                    continue;
                }
                kept.add(citation);
            } else if (citation.relationId() != null) {
                EvidenceItem relation = findRelationItem(bundle, citation.relationId());
                if (relation == null) {
                    issues.add(new ValidationIssue("CIT_INVALID_RELATION", ValidationSeverity.DROP,
                            target, "引用的知识关系不属于本次证据包"));
                    continue;
                }
                String quote = citation.quote() == null ? "" : citation.quote().trim();
                if (!quote.isEmpty()) {
                    if (quote.length() > MAX_QUOTE_CHARS) {
                        issues.add(new ValidationIssue("CIT_QUOTE_TOO_LONG",
                                ValidationSeverity.DROP, target,
                                "引用原文片段超过 " + MAX_QUOTE_CHARS + " 字"));
                        continue;
                    }
                    if (!relationContains(relation, quote)) {
                        issues.add(new ValidationIssue("CIT_QUOTE_NOT_FOUND",
                                ValidationSeverity.DROP, target, "关系引用片段与证据不匹配"));
                        continue;
                    }
                }
                if (!seen.add("RELATION:" + citation.relationId())) {
                    issues.add(new ValidationIssue("CIT_DUP", ValidationSeverity.DROP, target,
                            "同一知识关系重复引用"));
                    continue;
                }
                kept.add(citation);
            }
        }
        int max = Math.max(0, policy.maxCitations());
        if (kept.size() > max) {
            List<ModelCitation> limited = new ArrayList<>(kept.subList(0, max));
            for (int extra = max; extra < kept.size(); extra++) {
                issues.add(new ValidationIssue("CIT_OVER_LIMIT", ValidationSeverity.DROP,
                        "citations[" + extra + "]", "引用数量超过上限 " + max));
            }
            return limited;
        }
        return kept;
    }

    private RetrievalItem findChunkItem(List<RetrievalItem> items, Long chunkId) {
        if (items == null || chunkId == null) {
            return null;
        }
        for (RetrievalItem item : items) {
            if (item != null && "CHUNK".equals(item.type()) && chunkId.equals(item.chunkId())) {
                return item;
            }
        }
        return null;
    }

    private EvidenceItem findRelationItem(EvidenceBundle bundle, Long relationId) {
        if (bundle == null || relationId == null) {
            return null;
        }
        for (EvidenceItem item : bundle.ofKind(EvidenceItem.Kind.RELATION)) {
            if (relationId.equals(item.relationId()) || relationId.equals(item.refId())) {
                return item;
            }
        }
        return null;
    }

    /** 关系引用片段校验：证据文本或关系描述（运行期未注入描述时仅校验证据文本） */
    private boolean relationContains(EvidenceItem relation, String quote) {
        String normalizedQuote = QuoteNormalizer.normalize(quote);
        if (QuoteNormalizer.normalize(relation.text()).contains(normalizedQuote)) {
            return true;
        }
        Object description = relation.meta().get("description");
        return description != null
                && QuoteNormalizer.normalize(String.valueOf(description)).contains(normalizedQuote);
    }

    private boolean hasChunkRef(List<Integer> refs, EvidenceBundle bundle) {
        if (bundle == null || refs == null || refs.isEmpty()) {
            return false;
        }
        return refs.stream().anyMatch(ref -> bundle.kindOf(ref) == EvidenceItem.Kind.CHUNK);
    }

    private String normalizeKind(String value) {
        String text = value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
        return CLAIM_KINDS.contains(text) ? text : "SYNTHESIS";
    }
}
