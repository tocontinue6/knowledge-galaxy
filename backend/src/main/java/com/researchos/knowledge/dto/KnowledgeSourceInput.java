package com.researchos.knowledge.dto;

/**
 * 手工录入的知识来源（论文提及 / 原文证据）。
 * chunkId 可为空，只标文献与页码；section 与 mentionType 用于记录出现章节与提及类型。
 */
public record KnowledgeSourceInput(
        Long paperId,
        Long chunkId,
        Integer pageNumber,
        String section,
        String mentionType,
        String evidenceText
) {
}
