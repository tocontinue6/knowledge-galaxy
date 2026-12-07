package com.researchos.conversation.dto;

import java.math.BigDecimal;

/**
 * 引用展示项。pageNumber 为 PDF 物理页（1 起），前端据此跳转阅读器。
 */
public record CitationResponse(Long id, Long paperId, String paperTitle, Long chunkId,
                               Integer pageNumber, String evidenceText, BigDecimal score) {
}
