package com.researchos.knowledge.dto;

/**
 * 知识来源证据响应。pageNumber 为 PDF 物理页，用于跳转原文。
 */
public record KnowledgeSourceResponse(
        Long id,
        Long paperId,
        Long chunkId,
        Integer pageNumber,
        String evidenceText
) {
}
