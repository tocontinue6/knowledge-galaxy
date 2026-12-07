package com.researchos.conversation.dto;

import java.time.LocalDateTime;

/**
 * 会话列表项。projectId 为空表示通用助手会话；
 * isPinned/isFavorite 取 1/0，category 可为空。
 */
public record ConversationResponse(Long id, Long projectId, String title, Integer messageCount,
                                   LocalDateTime lastMessageAt, LocalDateTime createdAt,
                                   Integer isPinned, Integer isFavorite, String category) {
}
