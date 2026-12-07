package com.researchos.report.dto;

import java.time.LocalDateTime;

/**
 * 报告历史版本摘要，content 仅版本详情接口返回。
 */
public record ReportVersionResponse(
        Long id,
        Integer version,
        String title,
        Object content,
        String changeNote,
        LocalDateTime createdAt
) {
}
