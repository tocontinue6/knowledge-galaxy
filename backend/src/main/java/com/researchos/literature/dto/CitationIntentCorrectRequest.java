package com.researchos.literature.dto;

import java.math.BigDecimal;

/**
 * 人工纠错引用意图：intent 必填，其余字段可覆盖 AI 结果；note 写入纠错历史。
 */
public record CitationIntentCorrectRequest(
        String citationIntent,
        String relationType,
        String analysisText,
        Integer evidencePage,
        String evidenceText,
        BigDecimal confidence,
        String note
) {
}
