package com.researchos.conversation.dto;

import java.math.BigDecimal;

/**
 * 引用展示项。pageNumber 为 PDF 物理页（1 起），paragraphIndex 为 DOCX 段落序号；
 * 前端按存在的字段决定跳转阅读器页面或段落。evidenceType=RELATION 时 relationId 指向知识关系，
 * 前端跳转图谱而不是阅读器。
 */
public record CitationResponse(Long id, Long paperId, String paperTitle, Long chunkId,
                               Integer pageNumber, Integer paragraphIndex, String evidenceText,
                               BigDecimal score, Long relationId, String evidenceType) {
}
