package com.researchos.correction.dto;

import java.time.LocalDateTime;
import java.util.Map;

/**
 * 纠错历史响应：before/after 为字段快照。
 */
public record CorrectionHistoryResponse(
        Long id,
        Map<String, Object> before,
        Map<String, Object> after,
        String note,
        Long operatorId,
        String operatorName,
        LocalDateTime createdAt
) {
}
