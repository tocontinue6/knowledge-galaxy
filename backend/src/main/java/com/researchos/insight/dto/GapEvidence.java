package com.researchos.insight.dto;

/**
 * 空白分析证据：文献、页码与原文片段，用于跳转阅读器定位。
 */
public record GapEvidence(Long paperId, Integer pageNumber, String evidenceText) {
}
