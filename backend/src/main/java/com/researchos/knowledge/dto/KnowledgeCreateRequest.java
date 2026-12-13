package com.researchos.knowledge.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 手工创建知识。sourceType 固定 MANUAL、reviewStatus 固定 PENDING。
 */
public record KnowledgeCreateRequest(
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
        @Size(max = 20, message = "来源最多 20 条")
        List<KnowledgeSourceInput> sources
) {
}
