package com.researchos.agent;

import com.researchos.agent.tool.IntentDetector;
import com.researchos.agent.tool.ToolContext;
import com.researchos.agent.tool.ToolRegistry;
import com.researchos.agent.tool.ToolResult;
import com.researchos.citation.CitationService;
import com.researchos.citation.CitationService.ModelCitation;
import com.researchos.common.util.JsonUtils;
import com.researchos.conversation.Message;
import com.researchos.conversation.dto.CitationResponse;
import com.researchos.conversation.mapper.MessageMapper;
import com.researchos.literature.Paper;
import com.researchos.model.ModelClient;
import com.researchos.model.ModelProperties;
import com.researchos.model.PromptTemplates;
import com.researchos.retrieval.dto.RetrievalItem;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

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
    private final ModelClient modelClient;
    private final PromptTemplates promptTemplates;
    private final ModelProperties modelProperties;
    private final CitationService citationService;
    private final AgentEventPublisher eventPublisher;

    public AgentOrchestrator(AgentRunService agentRunService,
                             com.researchos.agent.mapper.AgentRunMapper runMapper,
                             MessageMapper messageMapper, ToolRegistry toolRegistry,
                             ModelClient modelClient, PromptTemplates promptTemplates,
                             ModelProperties modelProperties, CitationService citationService,
                             AgentEventPublisher eventPublisher) {
        this.agentRunService = agentRunService;
        this.runMapper = runMapper;
        this.messageMapper = messageMapper;
        this.toolRegistry = toolRegistry;
        this.modelClient = modelClient;
        this.promptTemplates = promptTemplates;
        this.modelProperties = modelProperties;
        this.citationService = citationService;
        this.eventPublisher = eventPublisher;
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

            agentRunService.updateStage(runId, "GENERATING");
            publish(runId, "agent_status", map("stage", "GENERATING", "label", "生成回答"));

            List<RetrievalItem> items = context.getRetrievalItems();
            if (items.isEmpty()) {
                streamAnswer(run, message.getId(), INSUFFICIENT_ANSWER);
                complete(run, message);
                return;
            }

            QaResult qa = generateAnswer(run, context);
            streamAnswer(run, message.getId(), qa.answer());
            if (agentRunService.isCancelled(runId)) {
                return;
            }

            agentRunService.updateStage(runId, "VALIDATING");
            publish(runId, "agent_status", map("stage", "VALIDATING", "label", "校验引用"));
            List<CitationResponse> citations = citationService.validateAndSave(message.getId(),
                    run.getProjectId(), qa.citations(), items);
            for (CitationResponse citation : citations) {
                publish(runId, "citation", map(
                        "citationId", String.valueOf(citation.id()),
                        "paperId", String.valueOf(citation.paperId()),
                        "paperTitle", citation.paperTitle(),
                        "pageNumber", citation.pageNumber(),
                        "evidenceText", citation.evidenceText(),
                        "score", citation.score() == null ? 0d : citation.score().doubleValue()));
            }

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
            complete(run, message);
        } catch (RuntimeException ex) {
            log.warn("Agent 运行失败 runId={} cause={}", runId, ex.getMessage());
            agentRunService.markFailed(runId, String.valueOf(AGENT_FAILED_CODE), ex.getMessage());
            updateMessageStatus(message.getId(), "FAILED");
            publish(runId, "run_failed", map("code", AGENT_FAILED_CODE,
                    "message", safe(ex.getMessage()), "retryable", true));
            eventPublisher.finish(runId);
        }
    }

    private void runTools(AgentRun run, ToolContext context) {
        executeTool(run, context, "get_project_context", Map.of());
        String type = run.getAgentType();

        if (IntentDetector.TASK_STATUS.equals(type)) {
            executeTool(run, context, "get_task_status", Map.of());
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

        List<RetrievalItem> items = context.getRetrievalItems();
        if (!items.isEmpty()) {
            RetrievalItem first = items.get(0);
            if ("CHUNK".equals(first.type()) && first.chunkId() != null) {
                executeTool(run, context, "get_citation_evidence", map("chunkId", first.chunkId()));
            }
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

    private QaResult generateAnswer(AgentRun run, ToolContext context) {
        String userPrompt = "用户问题：" + safe(run.getInputText())
                + "\n\n可用证据（[序号] 仅为本次证据编号，不是 chunkId）：\n"
                + context.getRetrievalContext();
        String raw = modelClient.complete(promptTemplates.qa(), userPrompt);
        QaResult parsed = parseQa(raw, context.getRetrievalItems());
        if (parsed == null) {
            String answer = raw == null || raw.isBlank() ? INSUFFICIENT_ANSWER : raw.trim();
            return new QaResult(answer, List.of());
        }
        return parsed;
    }

    private QaResult parseQa(String raw, List<RetrievalItem> retrievalItems) {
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
        return new QaResult(answer, citations);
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
        if (agentRunService.isCancelled(run.getId())) {
            return;
        }
        agentRunService.markCompleted(run.getId());
        Message patch = new Message();
        patch.setId(message.getId());
        patch.setStatus("COMPLETED");
        patch.setModelName(resolveModelName());
        messageMapper.updateById(patch);
        publish(run.getId(), "run_completed", map("messageId", String.valueOf(message.getId()),
                "usage", Map.of()));
        eventPublisher.finish(run.getId());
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

    private String resolveModelName() {
        boolean bailian = "bailian".equalsIgnoreCase(modelProperties.getProvider());
        boolean hasKey = modelProperties.getApiKey() != null && !modelProperties.getApiKey().isBlank();
        return bailian && hasKey ? modelProperties.getChatModel() : "mock(离线)";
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

    private record QaResult(String answer, List<ModelCitation> citations) {
    }
}
