package com.researchos.conversation.dto;

/**
 * 重新生成响应：旧回答标记 SUPERSEDED，新回答沿用原用户提问。
 */
public record RegenerateResponse(Long userMessageId, Long assistantMessageId, Long runId) {
}
