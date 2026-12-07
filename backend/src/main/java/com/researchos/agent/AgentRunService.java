package com.researchos.agent;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.researchos.agent.dto.AgentRunResponse;
import com.researchos.agent.dto.ToolCallResponse;
import com.researchos.agent.mapper.AgentRunMapper;
import com.researchos.agent.mapper.AgentToolCallMapper;
import com.researchos.citation.CitationService;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.common.util.JsonUtils;
import com.researchos.conversation.Message;
import com.researchos.conversation.dto.CitationResponse;
import com.researchos.conversation.mapper.MessageMapper;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * Agent 运行用例：生命周期状态、工具调用留痕、运行详情与取消。
 * 状态流转只允许从进行中进入终态，取消优先于失败，避免已取消的 run 被覆盖为 FAILED。
 */
@Service
public class AgentRunService {

    private static final List<String> ACTIVE_STATUS = List.of("PENDING", "RUNNING", "WAITING_USER_CONFIRMATION");

    private final AgentRunMapper runMapper;
    private final AgentToolCallMapper toolCallMapper;
    private final MessageMapper messageMapper;
    private final CitationService citationService;
    private final AgentEventPublisher eventPublisher;

    public AgentRunService(AgentRunMapper runMapper, AgentToolCallMapper toolCallMapper,
                           MessageMapper messageMapper, CitationService citationService,
                           AgentEventPublisher eventPublisher) {
        this.runMapper = runMapper;
        this.toolCallMapper = toolCallMapper;
        this.messageMapper = messageMapper;
        this.citationService = citationService;
        this.eventPublisher = eventPublisher;
    }

    public AgentRun createRun(Long projectId, Long conversationId, Long userId, String agentType, String inputText) {
        AgentRun run = new AgentRun();
        run.setProjectId(projectId);
        run.setConversationId(conversationId);
        run.setUserId(userId);
        run.setAgentType(agentType);
        run.setInputText(inputText);
        run.setStatus("PENDING");
        run.setCurrentStage("CREATED");
        runMapper.insert(run);
        return run;
    }

    public AgentRun requireOwned(Long runId, Long userId) {
        AgentRun run = runMapper.selectById(runId);
        if (run == null || (run.getDeleted() != null && run.getDeleted() != 0L)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "Agent 运行不存在");
        }
        if (!run.getUserId().equals(userId)) {
            throw new BusinessException(ResultCode.FORBIDDEN, "无权访问该运行记录");
        }
        return run;
    }

    public void markRunning(Long runId, String stage) {
        runMapper.update(null, new LambdaUpdateWrapper<AgentRun>()
                .eq(AgentRun::getId, runId)
                .eq(AgentRun::getStatus, "PENDING")
                .set(AgentRun::getStatus, "RUNNING")
                .set(AgentRun::getCurrentStage, stage)
                .set(AgentRun::getStartedAt, LocalDateTime.now()));
    }

    public void updateStage(Long runId, String stage) {
        runMapper.update(null, new LambdaUpdateWrapper<AgentRun>()
                .eq(AgentRun::getId, runId)
                .set(AgentRun::getCurrentStage, stage));
    }

    public void markCompleted(Long runId) {
        runMapper.update(null, new LambdaUpdateWrapper<AgentRun>()
                .eq(AgentRun::getId, runId)
                .ne(AgentRun::getStatus, "CANCELLED")
                .set(AgentRun::getStatus, "COMPLETED")
                .set(AgentRun::getCurrentStage, "COMPLETED")
                .set(AgentRun::getEndedAt, LocalDateTime.now()));
    }

    public void markWaitingConfirmation(Long runId) {
        runMapper.update(null, new LambdaUpdateWrapper<AgentRun>()
                .eq(AgentRun::getId, runId)
                .ne(AgentRun::getStatus, "CANCELLED")
                .set(AgentRun::getStatus, "WAITING_USER_CONFIRMATION")
                .set(AgentRun::getCurrentStage, "WAITING_USER_CONFIRMATION"));
    }

    public void markFailed(Long runId, String code, String message) {
        runMapper.update(null, new LambdaUpdateWrapper<AgentRun>()
                .eq(AgentRun::getId, runId)
                .ne(AgentRun::getStatus, "CANCELLED")
                .set(AgentRun::getStatus, "FAILED")
                .set(AgentRun::getCurrentStage, "FAILED")
                .set(AgentRun::getErrorCode, code)
                .set(AgentRun::getErrorMessage, truncate(message, 500))
                .set(AgentRun::getEndedAt, LocalDateTime.now()));
    }

    public boolean isCancelled(Long runId) {
        AgentRun run = runMapper.selectById(runId);
        return run != null && "CANCELLED".equals(run.getStatus());
    }

    public AgentRunResponse cancel(Long runId, Long userId) {
        AgentRun run = requireOwned(runId, userId);
        if (!ACTIVE_STATUS.contains(run.getStatus())) {
            throw new BusinessException(ResultCode.STATE_CONFLICT, "当前状态不允许取消");
        }
        runMapper.update(null, new LambdaUpdateWrapper<AgentRun>()
                .eq(AgentRun::getId, runId)
                .set(AgentRun::getStatus, "CANCELLED")
                .set(AgentRun::getCurrentStage, "CANCELLED")
                .set(AgentRun::getEndedAt, LocalDateTime.now()));
        messageMapper.update(null, new LambdaUpdateWrapper<Message>()
                .eq(Message::getAgentRunId, runId)
                .eq(Message::getDeleted, 0L)
                .in(Message::getStatus, List.of("STREAMING", "WAITING_CONFIRMATION"))
                .set(Message::getStatus, "CANCELLED"));
        eventPublisher.publish(runId, "agent_status", Map.of("stage", "CANCELLED", "label", "已取消"));
        eventPublisher.finish(runId);
        return detail(runId, userId);
    }

    public Long startToolCall(Long runId, String toolName, Map<String, Object> input) {
        AgentToolCall call = new AgentToolCall();
        call.setAgentRunId(runId);
        call.setToolName(toolName);
        call.setInputSummary(JsonUtils.toJson(input));
        call.setStatus("RUNNING");
        toolCallMapper.insert(call);
        return call.getId();
    }

    public void finishToolCall(Long toolCallId, String status, Map<String, Object> output,
                               int durationMs, String errorMessage) {
        if (toolCallId == null) {
            return;
        }
        AgentToolCall patch = new AgentToolCall();
        patch.setId(toolCallId);
        patch.setStatus(status);
        patch.setOutputSummary(JsonUtils.toJson(output));
        patch.setDurationMs(durationMs);
        patch.setErrorMessage(truncate(errorMessage, 500));
        toolCallMapper.updateById(patch);
    }

    public List<ToolCallResponse> toolCalls(Long runId) {
        return toolCallMapper.selectList(new LambdaQueryWrapper<AgentToolCall>()
                        .eq(AgentToolCall::getAgentRunId, runId)
                        .orderByAsc(AgentToolCall::getId))
                .stream()
                .map(call -> new ToolCallResponse(call.getId(), call.getToolName(), call.getStatus(),
                        call.getDurationMs(), call.getCreatedAt()))
                .toList();
    }

    public AgentRunResponse detail(Long runId, Long userId) {
        AgentRun run = requireOwned(runId, userId);
        Message message = assistantMessage(runId);
        List<CitationResponse> citations = message == null
                ? List.of() : citationService.listByMessage(message.getId());
        return new AgentRunResponse(run.getId(), run.getConversationId(), run.getProjectId(),
                run.getAgentType(), run.getStatus(), run.getCurrentStage(), run.getInputText(),
                message == null ? null : message.getId(), message == null ? "" : safe(message.getContent()),
                citations, toolCalls(runId), run.getErrorCode(), run.getErrorMessage(),
                run.getStartedAt(), run.getEndedAt());
    }

    public Message assistantMessage(Long runId) {
        List<Message> messages = messageMapper.selectList(new LambdaQueryWrapper<Message>()
                .eq(Message::getAgentRunId, runId)
                .eq(Message::getDeleted, 0L)
                .orderByDesc(Message::getId)
                .last("LIMIT 1"));
        return messages.isEmpty() ? null : messages.get(0);
    }

    private String safe(String value) {
        return value == null ? "" : value;
    }

    private String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() > max ? value.substring(0, max) : value;
    }
}
