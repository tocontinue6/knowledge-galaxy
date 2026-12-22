package com.researchos.annotation.dto;

import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 更新批注请求：只允许改批注内容、颜色与标签，原文、类型与位置不可变。
 * Zotero 导入的批注为只读，服务层会拒绝修改。
 */
public record AnnotationUpdateRequest(
        @Size(max = 2000, message = "批注内容不能超过 2000 个字符")
        String comment,
        String color,
        @Size(max = 20, message = "标签数量不能超过 20 个")
        List<String> tags
) {
}
