package com.researchos.annotation.dto;

import jakarta.validation.constraints.Size;

/**
 * 更新批注请求：只允许改批注内容与颜色，原文与位置不可变。
 */
public record AnnotationUpdateRequest(
        @Size(max = 2000, message = "批注内容不能超过 2000 个字符")
        String comment,
        String color
) {
}
