package com.researchos.agent;

import com.researchos.agent.answer.AnswerParser;
import com.researchos.agent.answer.AnswerValidator;
import com.researchos.agent.answer.AnswerPayload;
import com.researchos.agent.answer.ValidatedAnswer;
import com.researchos.agent.evidence.EvidenceBundle;
import com.researchos.agent.evidence.EvidenceFusionService;
import com.researchos.agent.evidence.EvidenceItem;
import com.researchos.agent.plan.AgentPlanCoordinator;
import com.researchos.agent.plan.ExecutionProperties;
import com.researchos.agent.plan.PlanRequest;
import com.researchos.agent.plan.RuleAgentPlanner;
import com.researchos.agent.plan.ToolPlan;
import com.researchos.agent.plan.ToolPlanStep;
import com.researchos.agent.task.AnswerPolicy;
import com.researchos.agent.task.ClassificationOutcome;
import com.researchos.agent.task.ExecutionPolicy;
import com.researchos.agent.task.PlanMode;
import com.researchos.agent.task.TaskClassification;
import com.researchos.agent.task.TaskClassificationContext;
import com.researchos.agent.task.TaskClassificationRequest;
import com.researchos.agent.task.TaskClassifier;
import com.researchos.agent.task.TaskPolicy;
import com.researchos.agent.task.TaskStrategy;
import com.researchos.agent.task.TaskStrategyResolver;
import com.researchos.agent.task.TaskType;
import com.researchos.agent.tool.IntentDetector;
import com.researchos.agent.tool.ToolContext;
import com.researchos.agent.tool.ToolRegistry;
import com.researchos.agent.tool.ToolResult;
import com.researchos.agent.usage.RunUsageService;
import com.researchos.agent.dto.RunContext;
import com.researchos.citation.CitationService;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.common.util.ClientIpContext;
import com.researchos.common.util.JsonUtils;
import com.researchos.conversation.Message;
import com.researchos.conversation.dto.CitationResponse;
import com.researchos.conversation.mapper.MessageMapper;
import com.researchos.glossary.GlossaryService;
import com.researchos.glossary.GlossaryService.Restatement;
import com.researchos.memory.dto.MemoryInjection;
import com.researchos.memory.service.MemoryContextService;
import com.researchos.literature.Paper;
import com.researchos.model.AiPreferenceService;
import com.researchos.model.EffectiveModelResolver;
import com.researchos.model.ModelClient;
import com.researchos.model.ModelCatalogService;
import com.researchos.model.ModelErrorMapper;
import com.researchos.model.PromptTemplates;
import com.researchos.observability.ModelCallContext;
import com.researchos.quota.QuotaService;
import com.researchos.retrieval.dto.RetrievalItem;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Agent 编排器：意图路由 -> 工具调用 -> 证据上下文 -> 模型回答 -> 引用校验 -> 流式推送。
 * 运行在独立线程池中，与浏览器连接解耦；每个阶段都检查取消标记，保证"停止生成"能及时生效。
 */
@Service
public class AgentOrchestrator {

    private static final Logger log = LoggerFactory.getLogger(AgentOrchestrator.class);
    private static final int STREAM_CHUNK_CHARS = 40;
    private static final long STREAM_DELAY_MS = 25L;
    private static final int PERSIST_INTERVAL_CHARS = 200;
    private static final int AGENT_FAILED_CODE = 50003;
    private static final String INSUFFICIENT_ANSWER =
            "项目资料不足，暂时无法基于项目资料回答这个问题。建议先上传并解析相关文献，或缩小问题范围后重试。";

    private final AgentRunService agentRunService;
    private final com.researchos.agent.mapper.AgentRunMapper runMapper;
    private final MessageMapper messageMapper;
    private final ToolRegistry toolRegistry;
    private final AgentPlanCoordinator planCoordinator;
    private final ExecutionProperties executionProperties;
    private final EvidenceFusionService evidenceFusionService;
    private final AnswerParser answerParser;
    private final PromptTemplates promptTemplates;
    private final CitationService citationService;
    private final AgentEventPublisher eventPublisher;
    private final EffectiveModelResolver modelResolver;
    private final RunUsageService runUsageService;
    private final QuotaService quotaService;
    private final GlossaryService glossaryService;
    private final AiPreferenceService aiPreferenceService;
    private final ModelCatalogService modelCatalogService;
    private final MemoryContextService memoryContextService;
    private final TaskClassifier taskClassifier;
    private final TaskStrategyResolver taskStrategyResolver;
    private final AnswerValidator answerValidator;

    public AgentOrchestrator(AgentRunService agentRunService,
                             com.researchos.agent.mapper.AgentRunMapper runMapper,
                             MessageMapper messageMapper, ToolRegistry toolRegistry,
                             PromptTemplates promptTemplates, CitationService citationService,
                             AgentEventPublisher eventPublisher, EffectiveModelResolver modelResolver,
                             RunUsageService runUsageService, QuotaService quotaService,
                             GlossaryService glossaryService, AiPreferenceService aiPreferenceService,
                             ModelCatalogService modelCatalogService,
                             AgentPlanCoordinator planCoordinator,
                             ExecutionProperties executionProperties,
                             EvidenceFusionService evidenceFusionService, AnswerParser answerParser,
                             MemoryContextService memoryContextService,
                             TaskClassifier taskClassifier,
                             TaskStrategyResolver taskStrategyResolver,
                             AnswerValidator answerValidator) {
        this.agentRunService = agentRunService;
        this.runMapper = runMapper;
        this.messageMapper = messageMapper;
        this.toolRegistry = toolRegistry;
        this.planCoordinator = planCoordinator;
        this.executionProperties = executionProperties;
        this.evidenceFusionService = evidenceFusionService;
        this.answerParser = answerParser;
        this.promptTemplates = promptTemplates;
        this.citationService = citationService;
        this.eventPublisher = eventPublisher;
        this.modelResolver = modelResolver;
        this.runUsageService = runUsageService;
        this.quotaService = quotaService;
        this.glossaryService = glossaryService;
        this.aiPreferenceService = aiPreferenceService;
        this.modelCatalogService = modelCatalogService;
        this.memoryContextService = memoryContextService;
        this.taskClassifier = taskClassifier;
        this.taskStrategyResolver = taskStrategyResolver;
        this.answerValidator = answerValidator;
    }

    public void execute(Long runId, String roleCode) {
        AgentRun run = runMapper.selectById(runId);
        if (run == null || "CANCELLED".equals(run.getStatus())) {
            return;
        }
        Message message = agentRunService.assistantMessage(runId);
        if (message == null) {
            agentRunService.markFailed(runId, String.valueOf(AGENT_FAILED_CODE), "运行缺少消息载体");
            return;
        }
        try {
            ClientIpContext.set(run.getClientIp());
            // 调用日志上下文：Agent 运行线程池没有安全上下文，显式写入用户与运行编号
            ModelCallContext.open(run.getUserId(), runId, null, "CHAT");
            agentRunService.markRunning(runId, "PLANNING");
            publish(runId, "run_started", map("runId", String.valueOf(runId),
                    "agentType", run.getAgentType()));
            publish(runId, "agent_status", map("stage", "PLANNING", "label", "理解问题"));

            RunContext runContext = parseContext(run);
            // 全局对话（无项目无论文）检索当前用户可访问的全部文献与知识；独立论文会话按绑定文献走单篇检索
            boolean globalScope = run.getProjectId() == null
                    && (runContext == null || runContext.paperId() == null);

            Restatement restatement = restateGlossary(run);
            if (agentRunService.isCancelled(runId)) {
                return;
            }

            // 规划与回答共用同一模型快照；档案不可用时在这里提前失败，避免工具执行后才发现
            EffectiveModelResolver.ResolvedModel execution = resolveExecution(run);

            // 任务分类：规则优先，复杂/模糊/多目标请求可由模型有限辅助（受配置开关控制）
            ClassificationOutcome classificationOutcome =
                    classifyTask(run, runContext, restatement, execution);
            TaskClassification classification = classificationOutcome.classification();
            TaskStrategy taskStrategy = taskStrategyResolver.resolve(classification);
            TaskPolicy taskPolicy = taskStrategyResolver.taskPolicy(classification.taskType());
            ExecutionPolicy executionPolicy =
                    taskStrategyResolver.executionPolicy(classification.taskType());
            publish(runId, "task_classified", map(
                    "taskType", classification.taskType().name(),
                    "objective", classification.objective(),
                    "complexity", classification.complexity(),
                    "source", classification.source().name(),
                    "status", classification.status().name()));

            publish(runId, "agent_status", map("stage", "RUNNING", "label", "调用工具"));
            ToolContext context = new ToolContext(runId, run.getProjectId(),
                    runContext == null ? null : runContext.paperId(),
                    run.getUserId(), roleCode, run.getInputText());
            if (runContext != null && runContext.contextPaperIds() != null) {
                context.setContextPaperIds(runContext.contextPaperIds());
            }
            Map<String, Object> trace = new LinkedHashMap<>();
            Map<String, Object> taskSnapshot = taskPayload(classification,
                    classificationOutcome.triggerSignals(), executionPolicy, taskStrategy.planMode());
            trace.put("task", taskSnapshot);
            // RunContext 可选快照：写入 context_json，历史数据缺字段按 null 处理
            agentRunService.saveTaskClassification(runId, JsonUtils.toJson(taskSnapshot));
            runTools(run, context, restatement, execution, trace);
            if (!context.hasUserOverview()) {
                // 保证项目/全局/单篇对话始终带有范围数据概览，避免数量/清单类问题被误判为资料不足
                executeTool(run, context, "get_project_context", Map.of());
            }
            if (agentRunService.isCancelled(runId)) {
                return;
            }

            agentRunService.updateStage(runId, "FUSING");
            publish(runId, "agent_status", map("stage", "FUSING", "label", "融合证据"));
            EvidenceBundle bundle = evidenceFusionService.fuse(context,
                    taskStrategy.evidenceProfile(), taskPolicy);
            publishEvidence(runId, bundle);
            trace.put("evidence", evidencePayload(bundle));
            agentRunService.saveAgentTrace(runId, trace);
            if (agentRunService.isCancelled(runId)) {
                return;
            }

            List<RetrievalItem> items = context.getRetrievalItems();
            if (bundle.isEmpty() && !context.hasUserOverview()) {
                streamAnswer(run, message.getId(), INSUFFICIENT_ANSWER);
                complete(run, message);
                return;
            }

            agentRunService.updateStage(runId, "GENERATING");
            publish(runId, "agent_status", map("stage", "GENERATING", "label", "生成回答"));

            // 个人记忆只进入提示词，不进入证据包与引用；按任务分类结果匹配任务策略，运行记录只保存使用的记忆 ID
            String memoryTaskType = classification.taskType().name();
            MemoryInjection memoryInjection = memoryContextService.assemble(run.getUserId(),
                    run.getProjectId(), memoryTaskType);
            String annotationBlock = memoryContextService.annotationBlock(run.getUserId(),
                    runContext == null ? null : runContext.paperId());
            if (!memoryInjection.memoryIds().isEmpty()) {
                agentRunService.saveMemoryIds(runId, memoryInjection.memoryIds());
            }
            ValidatedAnswer validated;
            boolean fallback = false;
            try {
                validated = generateAnswer(run, context, execution.client(), restatement, runContext,
                        bundle, memoryInjection.block(), annotationBlock, taskStrategy.answerPolicy());
            } catch (RuntimeException ex) {
                // 主模型失败时，按用户开关自动回退平台默认重跑一次；仅白名单账号可回退到平台 Key
                if (canFallback(execution) && modelResolver.canUsePlatformModel(run.getUserId())
                        && aiPreferenceService.fallbackEnabled(run.getUserId())) {
                    log.warn("主模型失败，自动回退平台模型 runId={} cause={}", runId, ex.getMessage());
                    execution = modelResolver.platformDefault(run.getUserId());
                    fallback = true;
                    validated = generateAnswer(run, context, execution.client(), restatement,
                            runContext, bundle, memoryInjection.block(), annotationBlock,
                            taskStrategy.answerPolicy());
                } else {
                    throw ex;
                }
            }
            AnswerPayload qa = validated.payload();
            // 演示模式不扣平台额度；平台真实调用按原规则计次
            if ("PLATFORM".equals(execution.billSource()) && !execution.offline()) {
                quotaService.consume(run.getUserId(), "CHAT", 1, "Agent 对话");
            }
            streamAnswer(run, message.getId(), qa.answer());
            if (agentRunService.isCancelled(runId)) {
                return;
            }
            publishClaims(runId, qa);
            trace.put("claims", claimsPayload(qa));
            trace.put("validation", validationPayload(validated));
            agentRunService.saveAgentTrace(runId, trace);

            agentRunService.updateStage(runId, "VALIDATING");
            publish(runId, "agent_status", map("stage", "VALIDATING", "label", "校验引用"));
            List<CitationResponse> citations = new ArrayList<>(citationService.validateAndSave(
                    message.getId(), run.getProjectId(),
                    runContext == null ? null : runContext.paperId(), run.getUserId(), roleCode,
                    qa.citations(), items));
            for (CitationResponse citation : citations) {
                publish(runId, "citation", map(
                        "citationId", String.valueOf(citation.id()),
                        "paperId", String.valueOf(citation.paperId()),
                        "paperTitle", citation.paperTitle(),
                        "pageNumber", citation.pageNumber(),
                        "paragraphIndex", citation.paragraphIndex(),
                        "evidenceText", citation.evidenceText(),
                        "relationId", citation.relationId() == null ? null
                                : String.valueOf(citation.relationId()),
                        "evidenceType", citation.evidenceType() == null ? "CHUNK"
                                : citation.evidenceType(),
                        "score", citation.score() == null ? 0d : citation.score().doubleValue()));
            }

            recordUsage(run, execution, qa, runContext, fallback);

            if (IntentDetector.KNOWLEDGE_WRITE.equals(run.getAgentType())) {
                recordPendingWrite(run);
                agentRunService.markWaitingConfirmation(runId);
                updateMessageStatus(message.getId(), "WAITING_CONFIRMATION");
                publish(runId, "agent_status", map("stage", "WAITING_USER_CONFIRMATION",
                        "label", "等待确认保存"));
                publish(runId, "run_completed", map("messageId", String.valueOf(message.getId()),
                        "usage", Map.of()));
                eventPublisher.finish(runId);
                return;
            }
            complete(run, message, execution.modelName());
        } catch (RuntimeException ex) {
            ResultCode code = ex instanceof BusinessException business
                    ? business.getResultCode() : ResultCode.AGENT_RUN_FAILED;
            ModelErrorMapper.MappedError mapped = ModelErrorMapper.map(ex, code);
            log.warn("Agent 运行失败 runId={} code={} cause={}", runId, mapped.code().getCode(),
                    mapped.message());
            String stored = mapped.suggestion() == null || mapped.suggestion().isBlank()
                    ? mapped.message() : mapped.message() + "；建议：" + mapped.suggestion();
            agentRunService.markFailed(runId, String.valueOf(mapped.code().getCode()), stored);
            updateMessageStatus(message.getId(), "FAILED");
            publish(runId, "run_failed", map("code", mapped.code().getCode(),
                    "message", mapped.message(), "suggestion", mapped.suggestion(),
                    "retryable", mapped.retryable()));
            eventPublisher.finish(runId);
        } finally {
            ModelCallContext.clear();
            ClientIpContext.clear();
        }
    }

    /**
     * 工具阶段改为计划驱动：规则计划器产出有序步骤，校验通过后逐步执行。
     * 选区提问绑定具体文献与位置，仍走专用链路，不进入通用计划。
     */
    private void runTools(AgentRun run, ToolContext context, Restatement restatement,
                          EffectiveModelResolver.ResolvedModel execution,
                          Map<String, Object> trace) {
        if (IntentDetector.SELECTION_ASK.equals(run.getAgentType())) {
            runSelectionTools(run, context);
            return;
        }
        String query = restatement.isEmpty() ? safe(run.getInputText()) : restatement.restatedText();
        PlanRequest request = new PlanRequest(run.getProjectId(), run.getUserId(),
                context.getRoleCode(), run.getAgentType(), query, parseContext(run));
        AgentPlanCoordinator.Outcome outcome = planCoordinator.plan(request,
                execution.client(), execution.offline());
        ToolPlan plan = outcome.plan();
        publishPlan(run.getId(), plan, outcome.degraded());
        trace.put("plan", planPayload(plan, outcome.degraded()));
        if (outcome.promptChars() > 0) {
            recordModelUsage(run, execution, "AGENT_PLAN", estimateTokens(outcome.promptChars()),
                    estimateTokens(outcome.completionChars()), false);
        }

        long deadline = System.currentTimeMillis()
                + Math.max(1000L, executionProperties.getMaxToolMillis());
        int executed = 0;
        for (ToolPlanStep step : plan.steps()) {
            if (agentRunService.isCancelled(run.getId())) {
                return;
            }
            if (executed >= executionProperties.getMaxTools()
                    || System.currentTimeMillis() > deadline) {
                context.setToolBudgetExhausted(true);
                log.warn("工具预算耗尽 runId={} executed={} steps={}", run.getId(), executed,
                        plan.steps().size());
                break;
            }
            Map<String, Object> args = resolveArgs(step.args(), context);
            if (args == null) {
                // 依赖上一步结果的步骤（如第二篇文献）数据不足时跳过，不中断整个运行
                continue;
            }
            executeTool(run, context, step.tool(), args);
            executed++;
        }
        attachFirstChunkEvidence(run, context);
    }

    /** 解析 $firstPaperId / $secondPaperId 占位符；数据不足返回 null 表示跳过该步骤 */
    private Map<String, Object> resolveArgs(Map<String, Object> args, ToolContext context) {
        Map<String, Object> resolved = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : args.entrySet()) {
            Object value = entry.getValue();
            if (RuleAgentPlanner.FIRST_PAPER_REF.equals(value)) {
                Long paperId = paperIdAt(context, 0);
                if (paperId == null) {
                    return null;
                }
                resolved.put(entry.getKey(), paperId);
            } else if (RuleAgentPlanner.SECOND_PAPER_REF.equals(value)) {
                Long paperId = paperIdAt(context, 1);
                if (paperId == null) {
                    return null;
                }
                resolved.put(entry.getKey(), paperId);
            } else {
                resolved.put(entry.getKey(), value);
            }
        }
        return resolved;
    }

    private Long paperIdAt(ToolContext context, int index) {
        List<Long> focusIds = context.getContextPaperIds();
        if (index < focusIds.size()) {
            return focusIds.get(index);
        }
        int target = index - focusIds.size();
        List<Paper> papers = context.getPapers();
        for (Paper paper : papers) {
            if (focusIds.contains(paper.getId())) {
                continue;
            }
            if (target == 0) {
                return paper.getId();
            }
            target--;
        }
        return null;
    }

    /** 工具轨迹摘要：只取可读的标量指标，不推送完整结果 */
    private Map<String, Object> toolSummary(ToolResult result) {
        Map<String, Object> summary = new LinkedHashMap<>();
        for (String key : List.of("hitCount", "count", "nodeCount", "edgeCount", "pathCount",
                "evidenceCount", "groupCount", "paperCount", "truncated", "status")) {
            Object value = result.summary().get(key);
            if (value != null) {
                summary.put(key, value);
            }
        }
        return summary;
    }

    /** 计划事件只暴露工具名、参数摘要与理由，不暴露模型内部推理 */
    private void publishPlan(Long runId, ToolPlan plan, boolean degraded) {
        publish(runId, "plan_ready", planPayload(plan, degraded));
    }

    private Map<String, Object> planPayload(ToolPlan plan, boolean degraded) {
        List<Map<String, Object>> steps = new ArrayList<>();
        int index = 1;
        for (ToolPlanStep step : plan.steps()) {
            steps.add(map("index", index++, "tool", step.tool(),
                    "argsSummary", summarizeArgs(step.args()), "reason", step.reason()));
        }
        return map("planner", plan.source(), "degraded", degraded, "steps", steps);
    }

    private Map<String, Object> summarizeArgs(Map<String, Object> args) {
        Map<String, Object> summary = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : args.entrySet()) {
            Object value = entry.getValue();
            summary.put(entry.getKey(), value instanceof String text && text.length() > 120
                    ? text.substring(0, 120) : value);
        }
        return summary;
    }

    /**
     * 选区提问的工具链：只读所选文献，检索也限定在该文献内，
     * 选区文本检索不到时退回问题本身，保证证据与引用落在同一篇文献。
     */
    private void runSelectionTools(AgentRun run, ToolContext context) {
        RunContext selection = parseContext(run);
        if (selection == null || selection.paperId() == null) {
            return;
        }
        Long paperId = selection.paperId();
        executeTool(run, context, "get_paper_detail", map("paperId", paperId));
        executeTool(run, context, "get_paper_chunks", map("paperId", paperId));
        String selectionQuery = selectionQuery(selection);
        executeTool(run, context, "search_papers",
                map("query", selectionQuery.isEmpty() ? run.getInputText() : selectionQuery,
                        "paperId", paperId));
        if (context.getRetrievalItems().isEmpty()) {
            executeTool(run, context, "search_papers",
                    map("query", run.getInputText(), "paperId", paperId));
        }
        attachFirstChunkEvidence(run, context);
    }

    /** 把首个召回分块的原文补进上下文，保证回答有可引用的具体证据 */
    private void attachFirstChunkEvidence(AgentRun run, ToolContext context) {
        List<RetrievalItem> items = context.getRetrievalItems();
        if (items.isEmpty()) {
            return;
        }
        RetrievalItem first = items.get(0);
        if ("CHUNK".equals(first.type()) && first.chunkId() != null) {
            executeTool(run, context, "get_citation_evidence", map("chunkId", first.chunkId()));
        }
    }

    /** 检索用选区文本：过长会拖慢关键词召回，只取前 500 字 */
    private String selectionQuery(RunContext selection) {
        String text = selection.selectionText() == null ? "" : selection.selectionText().trim();
        if (text.isEmpty()) {
            return "";
        }
        return text.length() > 500 ? text.substring(0, 500) : text;
    }

    private RunContext parseContext(AgentRun run) {
        if (run.getContextJson() == null || run.getContextJson().isBlank()) {
            return null;
        }
        try {
            return JsonUtils.fromJson(run.getContextJson(), RunContext.class);
        } catch (RuntimeException ex) {
            log.warn("运行上下文解析失败 runId={} cause={}", run.getId(), ex.getMessage());
            return null;
        }
    }

    private ToolResult executeTool(AgentRun run, ToolContext context, String name,
                                   Map<String, Object> args) {
        if (agentRunService.isCancelled(run.getId())) {
            return ToolResult.fail("已取消");
        }
        long startedAt = System.currentTimeMillis();
        Long callId = agentRunService.startToolCall(run.getId(), name,
                context.inputSummary(name, args));
        publish(run.getId(), "tool_started", map("toolCallId", String.valueOf(callId),
                "toolName", name));
        try {
            ToolResult result = toolRegistry.invoke(name, context, args);
            int durationMs = (int) (System.currentTimeMillis() - startedAt);
            boolean success = result.error() == null;
            agentRunService.finishToolCall(callId, success ? "COMPLETED" : "FAILED",
                    result.summary(), durationMs, result.error());
            publish(run.getId(), "tool_completed", map("toolCallId", String.valueOf(callId),
                    "toolName", name, "success", success, "durationMs", durationMs,
                    "summary", toolSummary(result)));
            return result;
        } catch (RuntimeException ex) {
            int durationMs = (int) (System.currentTimeMillis() - startedAt);
            agentRunService.finishToolCall(callId, "FAILED", Map.of("error", safe(ex.getMessage())),
                    durationMs, ex.getMessage());
            publish(run.getId(), "tool_completed", map("toolCallId", String.valueOf(callId),
                    "toolName", name, "success", false, "durationMs", durationMs,
                    "summary", map("error", safe(ex.getMessage()))));
            return ToolResult.fail(ex.getMessage());
        }
    }

    private void recordPendingWrite(AgentRun run) {
        Long callId = agentRunService.startToolCall(run.getId(), "create_knowledge_draft",
                Map.of("reason", "用户请求把回答保存为知识"));
        publish(run.getId(), "tool_started", map("toolCallId", String.valueOf(callId),
                "toolName", "create_knowledge_draft"));
        agentRunService.finishToolCall(callId, "WAITING_CONFIRMATION",
                Map.of("message", "等待用户确认后写入知识库"), 0, null);
        publish(run.getId(), "tool_completed", map("toolCallId", String.valueOf(callId),
                "toolName", "create_knowledge_draft", "success", true, "durationMs", 0));
    }

    /**
     * 上下文重述：命中项目术语表或疑似缩写时，先把问句改写为无歧义表述，
     * 并把命中术语写入运行上下文与事件流，供前端在回答下方展示释义。
     * 重述失败不影响回答，降级为原始问句。
     */
    private Restatement restateGlossary(AgentRun run) {
        try {
            Restatement restatement = glossaryService.restate(run.getProjectId(), run.getInputText());
            if (restatement.isEmpty()) {
                return restatement;
            }
            agentRunService.updateStage(run.getId(), "RESTATING");
            publish(run.getId(), "agent_status", map("stage", "RESTATING", "label", "术语重述"));
            saveGlossaryContext(run, restatement);
            publish(run.getId(), "glossary_restated", map("terms", restatement.hits()));
            return restatement;
        } catch (RuntimeException ex) {
            log.warn("术语重述失败 runId={} cause={}", run.getId(), ex.getMessage());
            return GlossaryService.EMPTY_RESTATEMENT;
        }
    }

    /** 重述结果合并进运行上下文，保留选区等既有字段，避免覆盖 */
    private void saveGlossaryContext(AgentRun run, Restatement restatement) {
        RunContext current = parseContext(run);
        RunContext base = current == null ? RunContext.EMPTY : current;
        agentRunService.saveContext(run.getId(), JsonUtils.toJson(base.withGlossary(restatement.hits())));
    }

    private ValidatedAnswer generateAnswer(AgentRun run, ToolContext context, ModelClient client,
                                           Restatement restatement, RunContext runContext,
                                           EvidenceBundle bundle, String memoryBlock,
                                           String annotationBlock, AnswerPolicy answerPolicy) {
        StringBuilder prompt = new StringBuilder();
        appendSelectionBlock(prompt, runContext);
        prompt.append("用户问题：")
                .append(restatement.isEmpty() ? safe(run.getInputText()) : restatement.restatedText());
        if (runContext != null && runContext.contextNote() != null
                && !runContext.contextNote().isBlank()) {
            prompt.append("\n\n").append(runContext.contextNote());
        }
        if (!restatement.isEmpty()) {
            prompt.append("\n\n术语重述（回答中请用「术语」标注下列被重述的术语）：\n")
                    .append(restatement.contextBlock());
        }
        if (memoryBlock != null && !memoryBlock.isBlank()) {
            prompt.append("\n\n").append(memoryBlock);
        }
        if (annotationBlock != null && !annotationBlock.isBlank()) {
            prompt.append("\n\n").append(annotationBlock);
        }
        String overview = context.getUserOverview();
        if (overview != null && !overview.isBlank()) {
            prompt.append("\n\n").append(overview);
        }
        String evidence = bundle.context().isBlank() ? context.getRetrievalContext() : bundle.context();
        prompt.append("\n\n可用证据（[n]=原文/知识，[R]=关系，[E]=关系证据；"
                        + "[序号] 仅为本次编号，不是 chunkId）：\n")
                .append(evidence);
        if (bundle.insufficient() && (overview == null || overview.isBlank())) {
            prompt.append("\n\n证据不足约束：本次没有可引用的原文分块或相关度过低。"
                    + "不得给出确定结论，不得用领域常识补充；只能陈述已审核知识或关系线索，"
                    + "并明确说明缺少原文依据。");
        }
        String userPrompt = prompt.toString();
        String raw = client.complete(promptTemplates.qa(), userPrompt);
        AnswerPayload parsed = answerParser.parse(raw, context.getRetrievalItems(),
                userPrompt.length());
        if (parsed == null) {
            String answer = raw == null || raw.isBlank() ? INSUFFICIENT_ANSWER : raw.trim();
            return new ValidatedAnswer(new AnswerPayload(answer, List.of(), List.of(),
                    userPrompt.length()), List.of(), false, false, false);
        }
        return answerValidator.validate(parsed, bundle, context.getRetrievalItems(), answerPolicy);
    }

    /** 选区提问的原文与位置约束：PDF 用页码，DOCX 用标题路径/段落；回答必须基于所选文献 */
    private void appendSelectionBlock(StringBuilder prompt, RunContext runContext) {
        if (runContext == null || runContext.selectionText() == null
                || runContext.selectionText().isBlank()) {
            return;
        }
        if (runContext.paragraphSelection()) {
            prompt.append("用户在 Word 文献#").append(runContext.paperId());
            if (runContext.titlePath() != null && !runContext.titlePath().isBlank()) {
                prompt.append(" 的标题路径「").append(runContext.titlePath()).append("」");
            }
            prompt.append(" 第").append(runContext.paragraphIndex()).append(" 段");
            if (runContext.charOffset() != null) {
                prompt.append("（字符偏移 ").append(runContext.charOffset()).append("）");
            }
            prompt.append("选中了以下原文：\n").append(runContext.selectionText().trim())
                    .append("\n\n回答必须基于所选文献，并优先引用该段落对应的分块。\n\n");
            return;
        }
        prompt.append("用户在文献#").append(runContext.paperId())
                .append(" 第").append(runContext.pageFrom()).append("页");
        if (runContext.pageTo() != null && !runContext.pageTo().equals(runContext.pageFrom())) {
            prompt.append("至第").append(runContext.pageTo()).append("页");
        }
        prompt.append("选中了以下原文：\n").append(runContext.selectionText().trim())
                .append("\n\n回答必须基于所选文献，并优先引用选中页对应的分块。\n\n");
    }

    private void streamAnswer(AgentRun run, Long messageId, String answer) {
        StringBuilder content = new StringBuilder();
        int persistedChars = 0;
        for (int index = 0; index < answer.length(); index += STREAM_CHUNK_CHARS) {
            if (agentRunService.isCancelled(run.getId())) {
                updateMessageContent(messageId, content.toString());
                return;
            }
            String delta = answer.substring(index, Math.min(index + STREAM_CHUNK_CHARS, answer.length()));
            content.append(delta);
            publish(run.getId(), "content_delta", Map.of("delta", delta));
            if (content.length() - persistedChars >= PERSIST_INTERVAL_CHARS) {
                updateMessageContent(messageId, content.toString());
                persistedChars = content.length();
            }
            sleep();
        }
        updateMessageContent(messageId, content.toString());
    }

    private void complete(AgentRun run, Message message) {
        complete(run, message, modelResolver.platformModelName());
    }

    private void complete(AgentRun run, Message message, String modelName) {
        if (agentRunService.isCancelled(run.getId())) {
            return;
        }
        agentRunService.markCompleted(run.getId());
        Message patch = new Message();
        patch.setId(message.getId());
        patch.setStatus("COMPLETED");
        patch.setModelName(modelName);
        messageMapper.updateById(patch);
        publish(run.getId(), "run_completed", map("messageId", String.valueOf(message.getId()),
                "usage", Map.of()));
        eventPublisher.finish(run.getId());
    }

    /** 任务分类：模型客户端取自当前运行快照，离线或 mock 提供方不得发起模型调用；用量记 TASK_CLASSIFY */
    private ClassificationOutcome classifyTask(AgentRun run, RunContext runContext,
                                               Restatement restatement,
                                               EffectiveModelResolver.ResolvedModel execution) {
        String message = restatement.isEmpty() ? safe(run.getInputText()) : restatement.restatedText();
        TaskClassificationRequest request = new TaskClassificationRequest(
                message, conversationType(run, runContext), run.getProjectId(),
                runContext == null ? null : runContext.paperId(),
                runContext == null ? null : runContext.contextPaperIds(),
                runContext != null && runContext.selectionText() != null
                        && !runContext.selectionText().isBlank(),
                run.getAgentType(), Map.of());
        boolean offline = execution.offline() || "mock".equalsIgnoreCase(execution.provider());
        ClassificationOutcome outcome = taskClassifier.classify(request,
                new TaskClassificationContext(execution.client(), offline));
        if (outcome.promptChars() > 0) {
            recordModelUsage(run, execution, "TASK_CLASSIFY", estimateTokens(outcome.promptChars()),
                    estimateTokens(outcome.completionChars()), false);
        }
        TaskClassification classification = outcome.classification();
        log.info("任务分类 runId={} taskType={} source={} status={} degradedReason={} complexity={}",
                run.getId(), classification.taskType(), classification.source(),
                classification.status(), classification.degradedReason(), classification.complexity());
        return outcome;
    }

    private String conversationType(AgentRun run, RunContext runContext) {
        if (run.getProjectId() != null) {
            return "PROJECT";
        }
        if (runContext != null && runContext.paperId() != null) {
            return "PAPER";
        }
        return "GLOBAL";
    }

    /** 轨迹中的任务快照：含服务端策略字段（仅审计/回放可见，不进入 SSE 事件） */
    private Map<String, Object> taskPayload(TaskClassification classification,
                                            List<String> triggerSignals,
                                            ExecutionPolicy executionPolicy, PlanMode planMode) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("taskType", classification.taskType().name());
        payload.put("subTasks", classification.subTasks().stream().map(TaskType::name).toList());
        payload.put("objective", classification.objective());
        payload.put("complexity", classification.complexity());
        payload.put("source", classification.source().name());
        payload.put("status", classification.status().name());
        if (classification.degradedReason() != null) {
            payload.put("degradedReason", classification.degradedReason().name());
        }
        payload.put("triggerSignals", triggerSignals);
        payload.put("planMode", planMode.name());
        payload.put("riskLevel", executionPolicy.riskLevel());
        payload.put("requiresUserConfirmation", executionPolicy.requiresUserConfirmation());
        return payload;
    }

    private Map<String, Object> validationPayload(ValidatedAnswer validated) {
        List<Map<String, Object>> issues = validated.issues().stream()
                .map(issue -> map("code", issue.code(), "severity", issue.severity().name(),
                        "target", issue.target(), "message", issue.message()))
                .toList();
        return map("modified", validated.modified(),
                "hasDroppedCitations", validated.hasDroppedCitations(),
                "hasDowngradedClaims", validated.hasDowngradedClaims(),
                "issues", issues);
    }

    /**
     * 严格按运行创建时的模型快照执行，null 表示平台默认；
     * 档案被停用或删除时抛 42211，避免静默切换成其他模型。
     */
    private EffectiveModelResolver.ResolvedModel resolveExecution(AgentRun run) {
        EffectiveModelResolver.ResolvedModel model =
                modelResolver.resolveSnapshot(run.getUserId(), run.getModelProfileId());
        log.info("Agent 运行使用模型 runId={} profileId={} modelName={} billSource={} offline={}",
                run.getId(), model.profileId(), model.modelName(), model.billSource(),
                model.offline());
        return model;
    }

    /** 只有 BYOK 主模型才需要回退；平台默认本身已是兜底 */
    private boolean canFallback(EffectiveModelResolver.ResolvedModel execution) {
        return !execution.offline() && !"PLATFORM".equals(execution.billSource());
    }

    /** 用量按字符数折算 token；规划调用与回答调用共用同一套计费规则，写入失败只告警。 */
    private void recordUsage(AgentRun run, EffectiveModelResolver.ResolvedModel execution,
                             AnswerPayload qa, RunContext context, boolean fallback) {
        String action = context != null && context.paperId() != null ? "SELECTION_ASK" : "CHAT";
        recordModelUsage(run, execution, action, estimateTokens(qa.promptChars()),
                estimateTokens(qa.answer().length()), fallback);
    }

    private void recordModelUsage(AgentRun run, EffectiveModelResolver.ResolvedModel execution,
                                  String action, int promptTokens, int completionTokens,
                                  boolean fallback) {
        try {
            long inputMicros = execution.inputPriceMicros();
            long outputMicros = execution.outputPriceMicros();
            int multiplierBp = 10_000;
            boolean free = false;
            if ("PLATFORM".equals(execution.billSource()) && !execution.offline()) {
                Optional<ModelCatalogService.PlatformPricing> pricing =
                        modelCatalogService.platformPricing(execution.modelName());
                if (pricing.isPresent()) {
                    ModelCatalogService.PlatformPricing item = pricing.get();
                    inputMicros = item.inputPriceMicros();
                    outputMicros = item.outputPriceMicros();
                    multiplierBp = item.multiplierBp();
                    free = item.free();
                }
            }
            // 先按千 token 单价算基础费用，再乘倍率；限时免费直接记 0
            long costMicros = free ? 0L
                    : (promptTokens * inputMicros + completionTokens * outputMicros)
                            * multiplierBp / 10_000_000L;
            runUsageService.record(run.getId(), null, run.getUserId(), run.getProjectId(),
                    execution.profileId(), execution.billSource(), multiplierBp,
                    execution.modelName(), fallback, action, promptTokens, completionTokens,
                    costMicros);
        } catch (RuntimeException ex) {
            log.warn("用量记录失败 runId={} cause={}", run.getId(), ex.getMessage());
        }
    }

    private int estimateTokens(int chars) {
        return (int) Math.ceil(chars / 1.6);
    }

    private void updateMessageContent(Long messageId, String content) {
        Message patch = new Message();
        patch.setId(messageId);
        patch.setContent(content);
        messageMapper.updateById(patch);
    }

    private void updateMessageStatus(Long messageId, String status) {
        Message patch = new Message();
        patch.setId(messageId);
        patch.setStatus(status);
        messageMapper.updateById(patch);
    }

    private void publish(Long runId, String event, Map<String, Object> data) {
        eventPublisher.publish(runId, event, data);
    }

    private void sleep() {
        try {
            Thread.sleep(STREAM_DELAY_MS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("生成过程被中断");
        }
    }

    private String safe(String value) {
        return value == null ? "" : value;
    }

    private Map<String, Object> map(Object... pairs) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            result.put(String.valueOf(pairs[i]), pairs[i + 1]);
        }
        return result;
    }

    /** 证据事件：只给计数、冲突信号与前 10 条关系摘要，不推送完整证据全文 */
    private void publishEvidence(Long runId, EvidenceBundle bundle) {
        publish(runId, "evidence_ready", evidencePayload(bundle));
    }

    private Map<String, Object> evidencePayload(EvidenceBundle bundle) {
        List<Map<String, Object>> relations = bundle.ofKind(EvidenceItem.Kind.RELATION).stream()
                .limit(10)
                .map(item -> map("relationId", item.relationId(),
                        "type", item.meta().get("relationType"),
                        "label", item.meta().get("label"),
                        "sourceId", item.meta().get("sourceId"),
                        "targetId", item.meta().get("targetId"),
                        "sourceTitle", item.meta().get("sourceTitle"),
                        "targetTitle", item.meta().get("targetTitle"),
                        "confidence", item.score(),
                        "judgmentType", item.meta().get("judgmentType"),
                        "paperId", item.paperId(), "pageNumber", item.pageNumber()))
                .toList();
        List<Map<String, Object>> conflicts = bundle.conflicts().stream()
                .map(conflict -> map("pairKey", conflict.pairKey(),
                        "leftTitle", conflict.leftTitle(), "rightTitle", conflict.rightTitle(),
                        "leftType", conflict.leftType(), "rightType", conflict.rightType()))
                .toList();
        return map(
                "chunkCount", bundle.count("chunk"),
                "knowledgeCount", bundle.count("knowledge"),
                "relationCount", bundle.count("relation"),
                "relationEvidenceCount", bundle.count("relationEvidence"),
                "truncated", bundle.truncated(),
                "budgetExhausted", bundle.budgetExhausted(),
                "insufficient", bundle.insufficient(),
                "assessment", assessmentPayload(bundle.assessment()),
                "conflicts", conflicts,
                "relations", relations);
    }

    /** 证据评估载荷（稳定字段 + v1 扩展字段）；旧字段 insufficient 恒等于 status == INSUFFICIENT */
    private Map<String, Object> assessmentPayload(com.researchos.agent.evidence.EvidenceAssessment assessment) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("status", assessment.status().name());
        payload.put("evidenceCount", assessment.evidenceCount());
        payload.put("originalChunkCount", assessment.originalChunkCount());
        payload.put("knowledgeCount", assessment.knowledgeCount());
        payload.put("relationCount", assessment.relationCount());
        payload.put("relationEvidenceCount", assessment.relationEvidenceCount());
        payload.put("retrievalSucceeded", assessment.retrievalSucceeded());
        payload.put("citationAvailable", assessment.citationAvailable());
        payload.put("conflictDetected", assessment.conflictDetected());
        payload.put("budgetTruncated", assessment.budgetTruncated());
        payload.put("insufficientReasons", assessment.insufficientReasons());
        payload.put("missingEvidenceTypes", assessment.missingEvidenceTypes());
        payload.put("assessmentVersion", assessment.assessmentVersion());
        return payload;
    }

    /** 断言事件：正文之后的结论依据，前端按 FACT/SYNTHESIS/INFERENCE 分区展示 */
    private void publishClaims(Long runId, AnswerPayload payload) {
        publish(runId, "answer_claims", map("claims", claimsPayload(payload)));
    }

    private List<Map<String, Object>> claimsPayload(AnswerPayload payload) {
        return payload.claims().stream()
                .map(claim -> map("text", claim.text(), "kind", claim.kind(),
                        "evidenceRefs", claim.evidenceRefs(), "downgraded", claim.downgraded()))
                .toList();
    }
}
