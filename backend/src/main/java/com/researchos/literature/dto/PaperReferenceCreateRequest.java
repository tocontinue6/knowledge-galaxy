package com.researchos.literature.dto;

import jakarta.validation.constraints.Size;

/**
 * 引用关系新增请求：citedTitle 与 rawText 至少填一项，其余字段可空。
 */
public record PaperReferenceCreateRequest(
        @Size(max = 1000, message = "被引文献标题不能超过 1000 个字符")
        String citedTitle,
        @Size(max = 255, message = "被引文献 DOI 不能超过 255 个字符")
        String citedDoi,
        Integer citedYear,
        @Size(max = 4000, message = "原始引用文本不能超过 4000 个字符")
        String rawText
) {
}
