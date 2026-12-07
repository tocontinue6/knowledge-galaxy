package com.researchos.agent.dto;

/**
 * 用户确认写操作后的结果。knowledgeId 为空表示本次没有产生知识条目。
 */
public record ConfirmRunResponse(Long runId, String status, Long knowledgeId) {
}
