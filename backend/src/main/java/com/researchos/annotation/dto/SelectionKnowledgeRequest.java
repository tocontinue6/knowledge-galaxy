package com.researchos.annotation.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 选中文本保存为知识请求：content 为待存知识正文，selectedText 作为来源证据留存。
 */
public record SelectionKnowledgeRequest(
        @Size(max = 255, message = "标题不能超过 255 个字符")
        String title,
        @NotBlank(message = "知识内容不能为空")
        String content,
        @Min(value = 1, message = "页码必须从 1 开始")
        Integer pageNumber,
        @NotBlank(message = "选中文本不能为空")
        @Size(max = 4000, message = "选中文本不能超过 4000 个字符")
        String selectedText
) {
}
