package com.researchos.knowledge.dto;

import com.researchos.knowledge.KnowledgeSource;

import java.math.BigDecimal;

/**
 * 论文提及 / 原文证据响应。
 * pageNumber 为 PDF 物理页，用于跳转原文；relationId 非空表示该证据支撑一条知识关系。
 */
public record KnowledgeSourceResponse(
        Long id,
        Long knowledgeId,
        Long relationId,
        Long paperId,
        Long chunkId,
        Integer pageNumber,
        String section,
        String mentionType,
        String evidenceType,
        String evidenceText,
        BigDecimal confidence,
        String reviewStatus
) {

    /** 实体提及与关系证据共用同一张来源表，统一在这里映射，避免多处重复 */
    public static KnowledgeSourceResponse from(KnowledgeSource source) {
        if (source == null) {
            return null;
        }
        return new KnowledgeSourceResponse(source.getId(), source.getKnowledgeId(),
                source.getRelationId(), source.getPaperId(), source.getChunkId(),
                source.getPageNumber(), source.getSection(), source.getMentionType(),
                source.getEvidenceType(), source.getEvidenceText(), source.getConfidence(),
                source.getReviewStatus());
    }
}
