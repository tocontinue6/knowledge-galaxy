package com.researchos.agent.dto;

import com.researchos.conversation.dto.CitationResponse;
import com.researchos.glossary.dto.GlossaryHitResponse;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Agent 运行详情：断线重连时前端据此恢复状态、已生成内容、引用、工具明细与用量。
 * glossaryHits 为本次回答中被重述的术语；artifact 为后台文档动作的产物引用。
 */
public record AgentRunResponse(Long runId, Long conversationId, Long projectId, String agentType,
                               String status, String currentStage, String inputText, Long messageId,
                               String content, List<CitationResponse> citations,
                               List<ToolCallResponse> toolCalls, String errorCode, String errorMessage,
                               LocalDateTime startedAt, LocalDateTime endedAt,
                               Long modelProfileId, AgentRunUsageResponse usage,
                               List<GlossaryHitResponse> glossaryHits,
                               RunArtifactResponse artifact,
                               /** 计划、证据与结论依据：来自 context_json 的轨迹快照 */
                               Object plan, Object evidence, Object claims,
                               /** 本次注入使用的记忆编号列表（只存 ID，不返回记忆全文） */
                               List<Long> memoryIds) {
}
