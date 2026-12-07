package com.researchos.literature.dto;

/**
 * 引用意图分析结果：analyzed 本次分析条数，pending 仍待分析条数。
 */
public record CitationIntentResult(
        int analyzed,
        int pending,
        String message
) {
}
