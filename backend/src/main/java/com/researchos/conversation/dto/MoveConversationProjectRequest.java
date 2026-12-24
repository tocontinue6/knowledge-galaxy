package com.researchos.conversation.dto;

/**
 * 迁移会话的项目归属：projectId 为空表示移出项目，变为独立普通对话。
 * 迁移只修改会话归属，不改历史消息、引用与知识来源。
 */
public record MoveConversationProjectRequest(Long projectId) {
}
