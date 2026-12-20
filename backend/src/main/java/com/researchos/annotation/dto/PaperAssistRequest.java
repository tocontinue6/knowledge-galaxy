package com.researchos.annotation.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 阅读器 AI 请求：action 决定处理方式；EXPLAIN / SUMMARIZE / TRANSLATE 必须提供选中文本，
 * ASK 在未选中文本时按全文提问处理，question 必填。
 */
public record PaperAssistRequest(
        @NotBlank(message = "操作类型不能为空")
        String action,
        @Size(max = 4000, message = "选中文本不能超过 4000 个字符")
        String selectedText,
        Integer pageNumber,
        @Size(max = 1000, message = "问题不能超过 1000 个字符")
        String question
) {
}
