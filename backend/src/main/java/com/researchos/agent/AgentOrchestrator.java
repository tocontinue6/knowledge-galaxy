package com.researchos.agent;

import com.researchos.agent.tool.IntentDetector;
import com.researchos.agent.tool.ToolContext;
import com.researchos.agent.tool.ToolRegistry;
import com.researchos.agent.tool.ToolResult;
import com.researchos.agent.usage.RunUsageService;
import com.researchos.agent.dto.RunContext;
import com.researchos.citation.CitationService;
import com.researchos.citation.CitationService.ModelCitation;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.common.util.JsonUtils;
import com.researchos.conversation.Message;
import com.researchos.conversation.dto.CitationResponse;
import com.researchos.conversation.mapper.MessageMapper;
import com.researchos.glossary.GlossaryService;
import com.researchos.glossary.GlossaryService.Restatement;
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
    private final PromptTemplates promptTemplates;
    private final CitationService citationService;
    private final AgentEventPublisher eventPublisher;
    private final EffectiveModelResolver modelResolver;
    private final RunUsageService runUsageService;
    private final QuotaService quotaService;
    private final GlossaryService glossaryService;
    private final AiPreferenceService aiPreferenceService;
    private final ModelCatalogService modelCatalogService;

    public AgentOrchestrator(AgentRunService agentRunService,
                             com.researchos.agent.mapper.AgentRunMapper runMapper,
                             MessageMapper messageMapper, ToolRegistry toolRegistry,
                             PromptTemplates promptTemplates, CitationService citationService,
                             AgentEventPublisher eventPublisher, EffectiveModelResolver modelResolver,
                             RunUsageService runUsageService, QuotaService quotaService,
                             GlossaryService glossaryService, AiPreferenceService aiPreferenceService,
                             ModelCatalogService modelCatalogService) {
        this.agentRunService = agentRunService;
        this.runMapper = runMapper;
        this.messageMapper = messageMapper;
        this.toolRegistry = toolRegistry;
        this.promptTemplates = promptTemplates;
        this.citationService = citationService;
        this.eventPublisher = eventPublisher;
        this.modelResolver = modelResolver;
        this.runUsageService = runUsageService;
        this.quotaService = quotaService;
        this.glossaryService = glossaryService;
        this.aiPreferenceService = aiPreferenceService;
        this.modelCatalogService = modelCatalogService;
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
            // 调用日志上下文：Agent 运行线程池没有安全上下文，显式写入用户与运行编号
            ModelCallContext.open(run.getUserId(), runId, null, "CHAT");
            agentRunService.markRunning(runId, "PLANNING");
            publish(runId, "run_started", map("runId", String.valueOf(runId),
                    "agentType", run.getAgentType()));
            publish(runId, "agent_status", map("stage", "PLANNING", "label", "理解问题"));

            if (run.getProjectId() == null) {
                streamAnswer(run, message.getId(), INSUFFICIENT_ANSWER);
                complete(run, message);
                return;
            }

            publish(runId, "agent_status", map("stage", "RUNNING", "label", "调用工具"));
            ToolContext context = new ToolContext(runId, run.getProjectId(), run.getUserId(),
                    roleCode, run.getInputText());
            runTools(run, context);
            if (agentRunService.isCancelled(runId)) {
                return;
            }

            Restatement restatement = restateGlossary(run);
            if (agentRunService.isCancelled(runId)) {
                return;
            }

            agentRunService.updateStage(runId, "GENERATING");
            publish(runId, "agent_status", map("stage", "GENERATING", "label", "生成回答"));

            List<RetrievalItem> items = context.getRetrievalItems();
            if (items.isEmpty()) {
                streamAnswer(run, message.getId(), INSUFFICIENT_ANSWER);
                complete(run, message);
                return;
            }

            EffectiveModelResolver.ResolvedModel execution = resolveExecution(run);
            RunContext runContext = parseContext(run);
            QaResult qa;
            boolean fallback = false;
            try {
                qa = generateAnswer(run, context, execution.client(), restatement, runContext);
            } catch (RuntimeException ex) {
                // 主模型失败时，按用户开关自动回退平台默认重跑一次
                if (canFallback(execution) && aiPreferenceService.fallbackEnabled(run.getUserId())) {
                    log.warn("主模型失败，自动回退平台模型 runId={} cause={}", runId, ex.getMessage());
                    execution = modelResolver.platformDefault();
                    fallback = true;
                    qa = generateAnswer(run, context, execution.client(), restatement, runContext);
                } else {
                    throw ex;
                }
            }
            // 演示模式不扣平台额度；平台真实调用按原规则计次
            if ("PLATFORM".equals(execution.billSource()) && !execution.offline()) {
                quotaService.consume(run.getUserId(), "CHAT", 1, "Agent 对话");
            }
            streamAnswer(run, message.getId(), qa.answer());
            if (agentRunService.isCancelled(runId)) {
                return;
            }

            agentRunService.updateStage(runId, "VALIDATING");
            publish(runId, "agent_status", map("stage", "VALIDATING", "label", "校验引用"));
            List<CitationResponse> citations = new ArrayList<>(citationService.validateAndSave(
                    message.getId(), run.getProjectId(), qa.citations(), items));
            ensureSelectionCitation(run, message.getId(), runContext, citations);
            for (CitationResponse citation : citations) {
                publish(runId, "citation", map(
                        "citationId", String.valueOf(citation.id()),
                        "paperId", String.valueOf(citation.paperId()),
                        "paperTitle", citation.paperTitle(),
                        "pageNumber", citation.pageNumber(),
                        "paragraphIndex", citation.paragraphIndex(),
                        "evidenceText", citation.evidenceText(),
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
        }
    }

    private void runTools(AgentRun run, ToolContext context) {
        executeTool(run, context, "get_project_context", Map.of());
        String type = run.getAgentType();

        if (IntentDetector.TASK_STATUS.equals(type)) {
            executeTool(run, context, "get_task_status", Map.of());
            return;
        }

        if (IntentDetector.SELECTION_ASK.equals(type)) {
            runSelectionTools(run, context);
            return;
        }

        if (IntentDetector.LITERATURE_ANALYSIS.equals(type) || IntentDetector.COMPARE.equals(type)) {
            executeTool(run, context, "list_project_papers", Map.of());
            List<Paper> papers = context.getPapers();
            if (!papers.isEmpty()) {
                executeTool(run, context, "get_paper_detail", map("paperId", papers.get(0).getId()));
                executeTool(run, context, "get_paper_chunks", map("paperId", papers.get(0).getId()));
                if (IntentDetector.COMPARE.equals(type) && papers.size() > 1) {
                    executeTool(run, context, "get_paper_detail", map("paperId", papers.get(1).getId()));
                }
            }
            executeTool(run, context, "search_knowledge", Map.of());
        }

        executeTool(run, context, "search_papers", map("query", run.getInputText()));

        attachFirstChunkEvidence(run, context);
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

    /** 选区提问必须至少有一条来自所选文献的引用，缺失时补一条分块或段落证据 */
    private void ensureSelectionCitation(AgentRun run, Long messageId, RunContext context,
                                         List<CitationResponse> citations) {
        if (context == null || context.paperId() == null || citations.stream()
                .anyMatch(citation -> context.paperId().equals(citation.paperId()))) {
            return;
        }
        CitationResponse extra = context.paragraphSelection()
                ? citationService.ensureParagraphCitation(messageId, run.getProjectId(),
                        context.paperId(), context.paragraphIndex())
                : citationService.ensurePaperCitation(messageId, run.getProjectId(),
                        context.paperId(), context.pageFrom(), context.pageTo());
        if (extra != null) {
            citations.add(extra);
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
                    "toolName", name, "success", success, "durationMs", durationMs));
            return result;
        } catch (RuntimeException ex) {
            int durationMs = (int) (System.currentTimeMillis() - startedAt);
            agentRunService.finishToolCall(callId, "FAILED", Map.of("error", safe(ex.getMessage())),
                    durationMs, ex.getMessage());
            publish(run.getId(), "tool_completed", map("toolCallId", String.valueOf(callId),
                    "toolName", name, "success", false, "durationMs", durationMs));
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

    private QaResult generateAnswer(AgentRun run, ToolContext context, ModelClient client,
                                    Restatement restatement, RunContext runContext) {
        StringBuilder prompt = new StringBuilder();
        appendSelectionBlock(prompt, runContext);
        prompt.append("用户问题：")
                .append(restatement.isEmpty() ? safe(run.getInputText()) : restatement.restatedText());
        if (!restatement.isEmpty()) {
            prompt.append("\n\n术语重述（回答中请用「术语」标注下列被重述的术语）：\n")
                    .append(restatement.contextBlock());
        }
        prompt.append("\n\n可用证据（[序号] 仅为本次证据编号，不是 chunkId）：\n")
                .append(context.getRetrievalContext());
        String userPrompt = prompt.toString();
        String raw = client.complete(promptTemplates.qa(), userPrompt);
        QaResult parsed = parseQa(raw, context.getRetrievalItems(), userPrompt.length());
        if (parsed == null) {
            String answer = raw == null || raw.isBlank() ? INSUFFICIENT_ANSWER : raw.trim();
            return new QaResult(answer, List.of(), userPrompt.length());
        }
        return parsed;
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

    private QaResult parseQa(String raw, List<RetrievalItem> retrievalItems, int promptChars) {
        if (raw == null) {
            return null;
        }
        int start = raw.indexOf('{');
        int end = raw.lastIndexOf('}');
        if (start < 0 || end <= start) {
            return null;
        }
        Map<?, ?> parsed = JsonUtils.fromJson(raw.substring(start, end + 1), Map.class);
        if (parsed == null || parsed.get("answer") == null) {
            return null;
        }
        String answer = String.valueOf(parsed.get("answer")).trim();
        if (answer.isEmpty()) {
            return null;
        }
        List<ModelCitation> citations = new ArrayList<>();
        if (parsed.get("citations") instanceof List<?> list) {
            for (Object node : list) {
                if (!(node instanceof Map<?, ?> map)) {
                    continue;
                }
                String quote = map.get("quote") == null ? "" : String.valueOf(map.get("quote"));
                Long id = toLong(map.get("chunkId"));
                if (id == null) {
                    // 新提示词要求模型输出 chunkId=null，由服务端按 paperId/页码/引文回填真实分块
                    id = resolveChunkId(map, quote, retrievalItems);
                }
                if (id == null) {
                    continue;
                }
                citations.add(new ModelCitation(id, quote));
            }
        }
        return new QaResult(answer, citations, promptChars);
    }

    private Long resolveChunkId(Map<?, ?> node, String quote, List<RetrievalItem> retrievalItems) {
        if (retrievalItems == null || retrievalItems.isEmpty()) {
            return null;
        }
        Long paperId = toLong(node.get("paperId"));
        Integer pageNumber = toInt(node.get("pageNumber"));
        String normalizedQuote = normalizeText(quote);
        Long fallback = null;
        for (RetrievalItem item : retrievalItems) {
            if (!"CHUNK".equals(item.type()) || item.chunkId() == null) {
                continue;
            }
            if (paperId != null && item.paperId() != null && !paperId.equals(item.paperId())) {
                continue;
            }
            if (pageNumber != null && item.pageNumber() != null && !pageNumber.equals(item.pageNumber())) {
                continue;
            }
            if (!normalizedQuote.isEmpty() && normalizeText(item.text()).contains(normalizedQuote)) {
                return item.chunkId();
            }
            if (fallback == null) {
                fallback = item.chunkId();
            }
        }
        return fallback;
    }

    private String normalizeText(String text) {
        return text == null ? "" : text.replaceAll("\\s+", " ").trim();
    }

    private Long toLong(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return Long.parseLong(text.trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private Integer toInt(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return Integer.parseInt(text.trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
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

    /** 用量按字符数折算 token；平台调用按模型目录的单价与倍率计费，写入失败只告警。 */
    private void recordUsage(AgentRun run, EffectiveModelResolver.ResolvedModel execution,
                             QaResult qa, RunContext context, boolean fallback) {
        try {
            String action = context != null && context.paperId() != null ? "SELECTION_ASK" : "CHAT";
            int promptTokens = estimateTokens(qa.promptChars());
            int completionTokens = estimateTokens(qa.answer().length());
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

    private record QaResult(String answer, List<ModelCitation> citations, int promptChars) {
    }
}
