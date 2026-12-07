package com.researchos.agent.dto;

import com.researchos.conversation.dto.CitationResponse;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Agent 运行详情：断线重连时前端据此恢复状态、已生成内容、引用与工具明细。
 */
public record AgentRunResponse(Long runId, Long conversationId, Long projectId, String agentType,
                               String status, String currentStage, String inputText, Long messageId,
                               String content, List<CitationResponse> citations,
                               List<ToolCallResponse> toolCalls, String errorCode, String errorMessage,
                               LocalDateTime startedAt, LocalDateTime endedAt) {
}
