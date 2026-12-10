package com.researchos.literature.dto;

/**
 * DOCX 段落视图：index 为段落序号（1 起），headingPath 为标题路径，供阅读器渲染与选区定位。
 */
public record PaperParagraphResponse(
        Integer index,
        String headingPath,
        String text
) {
}
