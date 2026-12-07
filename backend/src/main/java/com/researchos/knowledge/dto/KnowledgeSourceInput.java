package com.researchos.knowledge.dto;

/**
 * 手工录入的知识来源。chunkId 可为空，只标文献与页码。
 */
public record KnowledgeSourceInput(
        Long paperId,
        Long chunkId,
        Integer pageNumber,
        String evidenceText
) {
}
