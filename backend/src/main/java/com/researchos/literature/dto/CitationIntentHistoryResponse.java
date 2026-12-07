package com.researchos.literature.dto;

import java.time.LocalDateTime;
import java.util.Map;

/**
 * 引用意图纠错历史：before/after 为语义字段快照，便于追溯修改前后内容。
 */
public record CitationIntentHistoryResponse(
        Long id,
        Map<String, Object> before,
        Map<String, Object> after,
        String note,
        Long operatorId,
        String operatorName,
        LocalDateTime createdAt
) {
}
