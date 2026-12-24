package com.researchos.conversation.dto;

import java.time.LocalDateTime;

/**
 * 会话列表项。projectId 为空表示未绑定项目；paperId 非空表示论文会话；
 * modelProfileId 为会话锁定模型，effectiveModelProfileId 为解析后的有效模型（null=平台默认）。
 */
public record ConversationResponse(Long id, Long projectId, Long paperId, String paperTitle,
                                   Long modelProfileId, Long effectiveModelProfileId, String title,
                                   Integer messageCount, LocalDateTime lastMessageAt,
                                   LocalDateTime createdAt, Integer isPinned, Integer isFavorite,
                                   Integer archived, String category) {
}
