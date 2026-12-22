package com.researchos.reference.dto;

/**
 * 单条引用文献的学术检索结果摘要。
 * status: FOUND（找到并已入库，按 §2.4 定级为 HIGH/MEDIUM）、NO_MATCH（检索完成但无可靠候选，FAILED/LOW）、
 * ERROR（数据源均失败，未改动记录）。
 */
public record ReferenceSearchItemResponse(
        Long referenceId,
        Integer referenceIndex,
        String status,
        String matchStatus,
        String matchConfidence,
        String matchSource,
        String title,
        String doi,
        Integer year,
        String journal,
        boolean abstractAvailable,
        String oaStatus,
        String oaUrl,
        String landingPageUrl,
        String openalexId,
        String semanticScholarId,
        String message) {
}
