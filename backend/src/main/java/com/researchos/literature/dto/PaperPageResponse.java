package com.researchos.literature.dto;

/**
 * 单页文本。pageNumber 为 PDF 物理页序号（1 起），与阅读器跳转语义一致。
 */
public record PaperPageResponse(
        Integer pageNumber,
        String text,
        Integer charCount
) {
}
