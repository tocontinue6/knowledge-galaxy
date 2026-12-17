package com.researchos.agent.answer;

import com.researchos.agent.dto.ClaimView;
import com.researchos.citation.CitationService.ModelCitation;

import java.util.List;

/**
 * 模型输出的结构化结果：正文、断言、引用与提示词字符数。
 */
public record AnswerPayload(String answer, List<ClaimView> claims, List<ModelCitation> citations,
                            int promptChars) {

    public AnswerPayload {
        claims = claims == null ? List.of() : List.copyOf(claims);
        citations = citations == null ? List.of() : List.copyOf(citations);
    }
}
