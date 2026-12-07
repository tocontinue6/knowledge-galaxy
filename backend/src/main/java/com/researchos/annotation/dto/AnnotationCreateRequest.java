package com.researchos.annotation.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 新增批注请求：pageNumber 必填，quote 为选中原文，rects 为页内高亮矩形。
 */
public record AnnotationCreateRequest(
        @NotNull(message = "页码不能为空")
        @Min(value = 1, message = "页码必须从 1 开始")
        Integer pageNumber,
        @Size(max = 4000, message = "引用原文不能超过 4000 个字符")
        String quote,
        @Size(max = 2000, message = "批注内容不能超过 2000 个字符")
        String comment,
        String color,
        @Valid
        @Size(max = 200, message = "高亮矩形数量过多")
        List<NormalizedRect> rects
) {
}
