package com.researchos.literature.dto;

/**
 * 参考文献自动抽取结果：只返回本次新增条数，已存在的引用按 DOI / 标题去重跳过。
 */
public record ReferenceExtractionResponse(int createdCount) {
}
