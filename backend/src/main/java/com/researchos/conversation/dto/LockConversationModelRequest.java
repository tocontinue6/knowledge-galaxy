package com.researchos.conversation.dto;

/**
 * 会话锁定模型请求：modelProfileId 为空表示解除锁定。
 */
public record LockConversationModelRequest(Long modelProfileId) {
}
