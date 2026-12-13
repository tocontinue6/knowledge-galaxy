package com.researchos.knowledge.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 编辑知识内容。审核状态不在这里改，必须走 approve/reject。
 */
public record KnowledgeUpdateRequest(
        @NotBlank(message = "标题不能为空")
        @Size(max = 255, message = "标题不能超过 255 字")
        String title,

        @Size(max = 255, message = "别名不能超过 255 字")
        String alias,

        @NotBlank(message = "内容不能为空")
        @Size(max = 20000, message = "内容不能超过 20000 字")
        String content,

        String knowledgeType,
        @Size(max = 128, message = "研究领域不能超过 128 字")
        String researchField,
        @Size(max = 20, message = "标签最多 20 个")
        List<String> tags,
        @Size(max = 500, message = "纠错说明不能超过 500 字")
        String correctionNote
) {
}
