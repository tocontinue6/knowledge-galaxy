package com.researchos.settings.dto;

import java.time.LocalDateTime;

/**
 * 数据导出占位：MVP 返回可导出的数据规模，不生成真实压缩包。
 */
public record ExportSummaryResponse(LocalDateTime exportedAt, long projectCount, long paperCount,
                                    long knowledgeCount, long conversationCount, String note) {
}
