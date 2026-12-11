package com.researchos.literature.dto;

/**
 * 阅读器目录项，由分块的章节标题聚合而来。
 * level 为标题层级（1 起，按章节编号推断），供前端层级化展示。
 */
public record OutlineItem(
        String title,
        Integer pageNumber,
        Integer level
) {
}
