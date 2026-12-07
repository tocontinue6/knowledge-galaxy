package com.researchos.knowledge.dto;

import jakarta.validation.constraints.NotNull;

/**
 * 从指定文献提取候选知识。
 */
public record ExtractKnowledgeRequest(
        @NotNull(message = "文献 ID 不能为空")
        Long paperId
) {
}
