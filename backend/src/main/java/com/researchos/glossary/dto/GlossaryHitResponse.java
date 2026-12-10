package com.researchos.glossary.dto;

import java.util.List;

/**
 * 本次回答中被重述的术语：前端据此在回答下方展示可展开释义，
 * 也可由用户直接发起人工纠正回写术语表。
 */
public record GlossaryHitResponse(
        Long id,
        String term,
        String matchedText,
        String definition,
        String status,
        List<String> aliases
) {
}
