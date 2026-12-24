package com.researchos.conversation.dto;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 会话消息。ASSISTANT 消息带 agentRunId 与通过校验的引用列表；
 * USER 消息可带阅读器选区上下文 context。
 */
public record MessageResponse(Long id, Long conversationId, Long agentRunId, Long parentMessageId,
                              String role, String content, String status, String modelName,
                              LocalDateTime createdAt, List<CitationResponse> citations,
                              SelectionContext context) {
}
