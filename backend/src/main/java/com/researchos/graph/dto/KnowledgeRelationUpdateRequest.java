package com.researchos.graph.dto;

import jakarta.validation.constraints.Size;

/**
 * 编辑知识关系：只允许调整类型、标签与说明，端点不允许修改。
 */
public record KnowledgeRelationUpdateRequest(
        @Size(max = 32, message = "关系类型不能超过 32 字")
        String relationType,

        @Size(max = 255, message = "关系标签不能超过 255 字")
        String label,

        @Size(max = 1000, message = "关系说明不能超过 1000 字")
        String description
) {
}
