package com.researchos.knowledge.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 重复知识候选：duplicateOfId / canonicalTitle 指向项目内主节点，sourceCount 为当前节点来源数。
 */
public record KnowledgeDuplicateItem(
        Long id,
        String title,
        String knowledgeType,
        String content,
        String dedupStatus,
        Long duplicateOfId,
        String canonicalTitle,
        int sourceCount,
        BigDecimal confidence,
        LocalDateTime createdAt
) {
}
