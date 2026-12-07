package com.researchos.literature.dto;

/**
 * 阅读器目录项，由分块的章节标题聚合而来。
 */
public record OutlineItem(
        String title,
        Integer pageNumber
) {
}
