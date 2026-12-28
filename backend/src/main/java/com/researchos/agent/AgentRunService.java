package com.researchos.agent;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.researchos.agent.dto.AgentRunResponse;
import com.researchos.agent.dto.AgentRunUsageResponse;
import com.researchos.agent.dto.RunArtifactResponse;
import com.researchos.agent.dto.RunContext;
import com.researchos.agent.dto.ToolCallResponse;
import com.researchos.agent.mapper.AgentRunMapper;
import com.researchos.agent.mapper.AgentToolCallMapper;
import com.researchos.agent.usage.RunUsage;
import com.researchos.agent.usage.RunUsageService;
import com.researchos.citation.CitationService;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.common.util.JsonUtils;
import com.researchos.conversation.Message;
import com.researchos.conversation.dto.CitationResponse;
import com.researchos.conversation.mapper.MessageMapper;
import com.researchos.glossary.dto.GlossaryHitResponse;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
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
    private final RunUsageService runUsageService;

    public AgentRunService(AgentRunMapper runMapper, AgentToolCallMapper toolCallMapper,
                           MessageMapper messageMapper, CitationService citationService,
                           AgentEventPublisher eventPublisher, RunUsageService runUsageService) {
        this.runMapper = runMapper;
        this.toolCallMapper = toolCallMapper;
        this.messageMapper = messageMapper;
        this.citationService = citationService;
        this.eventPublisher = eventPublisher;
        this.runUsageService = runUsageService;
    }

    public AgentRun createRun(Long projectId, Long conversationId, Long userId, String agentType,
                              Long modelProfileId, String inputText) {
        AgentRun run = new AgentRun();
        run.setProjectId(projectId);
        run.setConversationId(conversationId);
        run.setUserId(userId);
        run.setAgentType(agentType);
        run.setModelProfileId(modelProfileId);
        run.setClientIp(com.researchos.common.util.ClientIpContext.current());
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
        RunUsage usage = runUsageService.latestByRun(runId);
        AgentRunUsageResponse usageResponse = usage == null ? null
                : new AgentRunUsageResponse(usage.getPromptTokens(), usage.getCompletionTokens(),
                        usage.getCostMicros(), usage.getBillSource(), usage.getModelName(),
                        usage.getFallback() != null && usage.getFallback() == 1);
        RunContext context = parseContext(run.getContextJson());
        Map<String, Object> trace = parseTrace(context);
        return new AgentRunResponse(run.getId(), run.getConversationId(), run.getProjectId(),
                run.getAgentType(), run.getStatus(), run.getCurrentStage(), run.getInputText(),
                message == null ? null : message.getId(), message == null ? "" : safe(message.getContent()),
                citations, toolCalls(runId), run.getErrorCode(), run.getErrorMessage(),
                run.getStartedAt(), run.getEndedAt(), run.getModelProfileId(), usageResponse,
                glossaryHits(context), artifact(run, context),
                trace.get("plan"), trace.get("evidence"), trace.get("claims"), memoryIds(context));
    }

    /** 保存计划、证据与结论依据的快照，供断线恢复与历史回放 */
    public void saveAgentTrace(Long runId, Map<String, Object> trace) {
        AgentRun run = runMapper.selectById(runId);
        if (run == null) {
            return;
        }
        RunContext base = parseContext(run.getContextJson());
        RunContext current = base == null ? RunContext.EMPTY : base;
        saveContext(runId, JsonUtils.toJson(current.withAgentTrace(JsonUtils.toJson(trace))));
    }

    private Map<String, Object> parseTrace(RunContext context) {
        if (context == null || context.agentTrace() == null || context.agentTrace().isBlank()) {
            return Map.of();
        }
        try {
            Map<?, ?> raw = JsonUtils.fromJson(context.agentTrace(), Map.class);
            if (raw == null) {
                return Map.of();
            }
            Map<String, Object> trace = new LinkedHashMap<>();
            raw.forEach((key, value) -> trace.put(String.valueOf(key), value));
            return trace;
        } catch (RuntimeException ex) {
            return Map.of();
        }
    }

    /** 运行期上下文快照（术语重述、选区、后台任务产物），断线恢复时随详情返回。 */
    public void saveContext(Long runId, String contextJson) {
        runMapper.update(null, new LambdaUpdateWrapper<AgentRun>()
                .eq(AgentRun::getId, runId)
                .set(AgentRun::getContextJson, contextJson));
    }

    /** 绑定后台文档任务：同一任务可能对应多条运行记录，完成时按 task_id 统一回写。 */
    public void bindTask(Long runId, Long taskId) {
        runMapper.update(null, new LambdaUpdateWrapper<AgentRun>()
                .eq(AgentRun::getId, runId)
                .set(AgentRun::getTaskId, taskId));
    }

    /** 按后台任务查找绑定的运行记录，用于把注入记忆编号回写到运行上下文 */
    public AgentRun findByTaskId(Long taskId) {
        if (taskId == null) {
            return null;
        }
        List<AgentRun> runs = runMapper.selectList(new LambdaQueryWrapper<AgentRun>()
                .eq(AgentRun::getTaskId, taskId)
                .eq(AgentRun::getDeleted, 0L)
                .orderByDesc(AgentRun::getId)
                .last("LIMIT 1"));
        return runs.isEmpty() ? null : runs.get(0);
    }

    /** 保存本次注入使用的记忆编号列表：只存 ID 不存全文，保留其余上下文 */
    public void saveMemoryIds(Long runId, List<Long> memoryIds) {
        if (runId == null || memoryIds == null || memoryIds.isEmpty()) {
            return;
        }
        AgentRun run = runMapper.selectById(runId);
        if (run == null) {
            return;
        }
        RunContext base = parseContext(run.getContextJson());
        RunContext current = base == null ? RunContext.EMPTY : base;
        saveContext(runId, JsonUtils.toJson(current.withMemories(memoryIds)));
    }

    /** 保存任务分类快照（可选字段）：只存分类结果 JSON，保留其余上下文，兼容历史数据 */
    public void saveTaskClassification(Long runId, String classificationJson) {
        if (runId == null || classificationJson == null || classificationJson.isBlank()) {
            return;
        }
        AgentRun run = runMapper.selectById(runId);
        if (run == null) {
            return;
        }
        RunContext base = parseContext(run.getContextJson());
        RunContext current = base == null ? RunContext.EMPTY : base;
        saveContext(runId, JsonUtils.toJson(current.withTaskClassification(classificationJson)));
    }

    public RunContext parseContext(String contextJson) {
        if (contextJson == null || contextJson.isBlank()) {
            return null;
        }
        return JsonUtils.fromJson(contextJson, RunContext.class);
    }

    private List<GlossaryHitResponse> glossaryHits(RunContext context) {
        return context == null || context.glossary() == null ? List.of() : context.glossary();
    }

    private List<Long> memoryIds(RunContext context) {
        return context == null || context.memoryIds() == null ? List.of() : context.memoryIds();
    }

    /** 后台文档动作的产物引用：taskId 为空表示同步问答，不返回产物。 */
    private RunArtifactResponse artifact(AgentRun run, RunContext context) {
        if (context == null || context.taskId() == null) {
            return null;
        }
        String type = context.artifactType() != null ? context.artifactType()
                : (context.summaryId() != null ? "SUMMARY" : null);
        Long id = context.artifactId() != null ? context.artifactId() : context.summaryId();
        String status = context.artifactStatus() != null ? context.artifactStatus()
                : (context.summaryStatus() != null ? context.summaryStatus() : run.getStatus());
        return new RunArtifactResponse(type, id, status, context.taskId(), false);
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
