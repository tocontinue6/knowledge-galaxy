package com.researchos.translation.dto;

/**
 * 双语对照段落：pageNumber 为 PDF 物理页，targetText 为空表示尚未翻译。
 */
public record TranslationSegmentResponse(
        Long id,
        Integer segmentIndex,
        Integer pageNumber,
        Integer paragraphIndex,
        String sourceText,
        String targetText,
        String status
) {
}
