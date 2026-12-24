package com.researchos.conversation.dto;

/**
 * 最近活跃会话：优先带论文的会话，没有时回落最近通用会话。
 */
public record RecentConversationResponse(Long conversationId, Long projectId, Long paperId, String paperTitle) {
}
