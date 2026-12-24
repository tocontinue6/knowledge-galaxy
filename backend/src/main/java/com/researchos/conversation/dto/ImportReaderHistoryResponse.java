package com.researchos.conversation.dto;

/**
 * 阅读器历史迁移结果；existing=true 表示命中幂等键，未重复创建。
 */
public record ImportReaderHistoryResponse(Long conversationId, int importedCount, boolean existing) {
}
