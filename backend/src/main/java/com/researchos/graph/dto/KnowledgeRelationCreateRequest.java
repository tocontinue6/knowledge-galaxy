package com.researchos.graph.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 手工创建知识关系（受控六类语义关联）。人工创建直接进入正式图谱（APPROVED）。
 * 关系类型只接受受控六类：SUPPORTS / USES / VERIFIES / SUPPORTS_CONCLUSION / IMPROVES / COMPARES。
 */
public record KnowledgeRelationCreateRequest(
        @NotNull(message = "起始知识不能为空")
        Long sourceKnowledgeId,

        @NotNull(message = "目标知识不能为空")
        Long targetKnowledgeId,

        @NotBlank(message = "关系类型不能为空")
        @Size(max = 32, message = "关系类型不能超过 32 字")
        String relationType,

        @Size(max = 255, message = "关系标签不能超过 255 字")
        String label,

        @Size(max = 1000, message = "关系说明不能超过 1000 字")
        String description,

        Long paperId,

        @Size(max = 2000, message = "证据片段不能超过 2000 字")
        String evidenceText
) {
}
