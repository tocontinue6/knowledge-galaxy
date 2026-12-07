package com.researchos.learning.dto;

/**
 * 学习路径中的单个步骤：关联知识节点 + 顺序理由 + 建议动作。
 */
public record LearningPathStep(
        Long knowledgeId,
        String title,
        String reason,
        String action
) {
}
