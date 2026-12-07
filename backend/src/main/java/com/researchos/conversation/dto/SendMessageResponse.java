package com.researchos.conversation.dto;

/**
 * 发送消息的即时响应：不等生成完成，前端凭 runId 订阅事件流。
 */
public record SendMessageResponse(Long userMessageId, Long assistantMessageId, Long runId) {
}
