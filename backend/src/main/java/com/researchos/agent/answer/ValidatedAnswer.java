package com.researchos.agent.answer;

import java.util.List;

/**
 * 校验后的回答：payload 为可落库/推送的最终载荷；
 * hasDroppedCitations / hasDowngradedClaims 供观测与回放（引用删除与断言降级已联动处理）。
 */
public record ValidatedAnswer(
        AnswerPayload payload,
        List<ValidationIssue> issues,
        boolean modified,
        boolean hasDroppedCitations,
        boolean hasDowngradedClaims) {

    public ValidatedAnswer {
        issues = issues == null ? List.of() : List.copyOf(issues);
    }
}
