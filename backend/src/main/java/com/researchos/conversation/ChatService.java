package com.researchos.conversation;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.researchos.agent.AgentOrchestrator;
import com.researchos.agent.AgentRun;
import com.researchos.agent.AgentRunService;
import com.researchos.agent.dto.ConfirmRunResponse;
import com.researchos.agent.dto.RunContext;
import com.researchos.agent.tool.IntentDetector;
import com.researchos.audit.AuditService;
import com.researchos.citation.CitationService;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.common.util.JsonUtils;
import com.researchos.conversation.dto.RegenerateResponse;
import com.researchos.conversation.dto.SaveKnowledgeRequest;
import com.researchos.conversation.dto.SelectionContext;
import com.researchos.conversation.dto.SendMessageRequest;
import com.researchos.conversation.dto.SendMessageResponse;
import com.researchos.conversation.mapper.ConversationMapper;
import com.researchos.conversation.mapper.MessageMapper;
import com.researchos.knowledge.KnowledgeService;
import com.researchos.knowledge.dto.KnowledgeResponse;
import com.researchos.knowledge.dto.KnowledgeSourceInput;
import com.researchos.literature.PaperService;
import com.researchos.memory.service.MemoryExtractionService;
import com.researchos.model.EffectiveModelResolver;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 对话用例：发送消息、重新生成、保存为知识、确认写操作。
 * 发送只负责落库并立即返回 runId，真正的生成由 Agent 线程池异步执行，
 * 因此浏览器断开不会中断回答。
 */
@Service
public class ChatService {

    private static final int TITLE_MAX_CHARS = 30;
    private static final int MAX_SELECTION_CHARS = 4000;
    private static final int MAX_CONTEXT_PAPERS = 20;
    private static final Pattern CONTEXT_NOTE_PAPER_PATTERN = Pattern.compile("文献\\s*#\\s*(\\d+)");

    private final ConversationService conversationService;
    private final ConversationMapper conversationMapper;
    private final MessageMapper messageMapper;
    private final AgentRunService agentRunService;
    private final AgentOrchestrator orchestrator;
    private final IntentDetector intentDetector;
    private final KnowledgeService knowledgeService;
    private final CitationService citationService;
    private final ThreadPoolTaskExecutor agentExecutor;
    private final AuditService auditService;
    private final EffectiveModelResolver modelResolver;
    private final MemoryExtractionService memoryExtractionService;
    private final PaperService paperService;

    public ChatService(ConversationService conversationService, ConversationMapper conversationMapper,
                       MessageMapper messageMapper, AgentRunService agentRunService,
                       AgentOrchestrator orchestrator, IntentDetector intentDetector,
                       KnowledgeService knowledgeService, CitationService citationService,
                       @Qualifier("agentExecutor") ThreadPoolTaskExecutor agentExecutor,
                       AuditService auditService, EffectiveModelResolver modelResolver,
                       MemoryExtractionService memoryExtractionService, PaperService paperService) {
        this.conversationService = conversationService;
        this.conversationMapper = conversationMapper;
        this.messageMapper = messageMapper;
        this.agentRunService = agentRunService;
        this.orchestrator = orchestrator;
        this.intentDetector = intentDetector;
        this.knowledgeService = knowledgeService;
        this.citationService = citationService;
        this.agentExecutor = agentExecutor;
        this.auditService = auditService;
        this.modelResolver = modelResolver;
        this.memoryExtractionService = memoryExtractionService;
        this.paperService = paperService;
    }

    public SendMessageResponse send(Long conversationId, Long userId, String roleCode,
                                    SendMessageRequest request) {
        Conversation conversation = conversationService.requireOwned(conversationId, userId, roleCode);
        // 显式选择优先，未指定时解析账号默认；结果写入运行快照，后续不再重新解析
        Long modelProfileId = modelResolver.resolveProfileId(userId, conversationId,
                conversation.getProjectId(), request.modelProfileId());
        String content = request.content().trim();
        SelectionContext selection = normalizeSelection(conversation, request.selection());
        String runContextJson = null;
        String messageContextJson = null;
        if (selection != null) {
            RunContext context = new RunContext(null, conversation.getPaperId(), selection.pageFrom(),
                    selection.pageTo(), selection.text(), null, null, null, null, null, null, null,
                    null, null, null, null, null);
            runContextJson = JsonUtils.toJson(context);
            messageContextJson = JsonUtils.toJson(selection);
        }
        Message userMessage = insertMessage(conversationId, "USER", content, "COMPLETED", null, null,
                messageContextJson);
        // 候选记忆规则提炼：只写候选表，需用户确认后才生效，失败不影响发送
        memoryExtractionService.extractFromChat(userId, conversation.getProjectId(),
                userMessage.getId(), content);
        if (runContextJson != null) {
            return startRun(conversation, userMessage, null, userId, roleCode, modelProfileId,
                    IntentDetector.SELECTION_ASK, runContextJson);
        }
        // 输入框「+」添加的论文作为结构化上下文进入 RunContext，说明文本仅进入回答提示词
        String contextNote = request.contextNote() == null ? null : request.contextNote().trim();
        if (contextNote != null && contextNote.isEmpty()) {
            contextNote = null;
        }
        List<Long> contextPaperIds = resolveContextPaperIds(conversation, userId, roleCode,
                request.contextPaperIds(), contextNote);
        Long boundPaperId = conversation.getProjectId() == null ? conversation.getPaperId() : null;
        String contextJson = null;
        if (!contextPaperIds.isEmpty() || contextNote != null || boundPaperId != null) {
            RunContext context = new RunContext(null, boundPaperId, null, null, null, null, null,
                    null, null, null, null, null, null, null, null, null, null, contextPaperIds,
                    contextNote);
            contextJson = JsonUtils.toJson(context);
        }
        return startRun(conversation, userMessage, null, userId, roleCode, modelProfileId,
                null, contextJson, contextNote);
    }

    public RegenerateResponse regenerate(Long messageId, Long userId, String roleCode) {
        Message oldMessage = requireAssistantMessage(messageId, userId, roleCode);
        Conversation conversation = conversationService.requireOwned(oldMessage.getConversationId(),
                userId, roleCode);
        Message userMessage = findUserMessage(oldMessage);
        if (userMessage == null) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "找不到可重新生成的用户提问");
        }
        Message patch = new Message();
        patch.setId(oldMessage.getId());
        patch.setStatus("SUPERSEDED");
        messageMapper.updateById(patch);

        Long modelProfileId = null;
        AgentRun oldRun = null;
        if (oldMessage.getAgentRunId() != null) {
            oldRun = agentRunService.requireOwned(oldMessage.getAgentRunId(), userId);
            modelProfileId = oldRun.getModelProfileId();
        }
        // 重新生成沿用原运行的附加论文（兼容历史运行把「【本轮附加参考资料】」拼在 input_text 的情况）
        RunContext oldContext = oldRun == null ? null : JsonUtils.fromJson(oldRun.getContextJson(), RunContext.class);
        String contextNote = oldContext == null ? null : oldContext.contextNote();
        List<Long> requestedPaperIds = oldContext == null ? null : oldContext.contextPaperIds();
        if (oldRun != null && oldRun.getInputText() != null && userMessage.getContent() != null
                && oldRun.getInputText().startsWith(userMessage.getContent())) {
            String remainder = oldRun.getInputText().substring(userMessage.getContent().length()).trim();
            if (remainder.startsWith("【本轮附加参考资料】")) {
                contextNote = remainder;
                if (requestedPaperIds == null || requestedPaperIds.isEmpty()) {
                    requestedPaperIds = parseContextPaperIds(remainder);
                }
            }
        }
        List<Long> contextPaperIds = resolveContextPaperIds(conversation, userId, roleCode,
                requestedPaperIds, contextNote);
        Long boundPaperId = conversation.getProjectId() == null ? conversation.getPaperId() : null;
        RunContext regenerateContext = null;
        if (oldContext != null && oldContext.selectionText() != null
                && !oldContext.selectionText().isBlank()) {
            regenerateContext = new RunContext(null, oldContext.paperId(), oldContext.pageFrom(),
                    oldContext.pageTo(), oldContext.selectionText(), null, null, null, null, null,
                    null, null, oldContext.paragraphIndex(), oldContext.charOffset(),
                    oldContext.titlePath(), null, null, contextPaperIds, contextNote);
        } else if (!contextPaperIds.isEmpty() || contextNote != null || boundPaperId != null) {
            regenerateContext = new RunContext(null, boundPaperId, null, null, null, null, null,
                    null, null, null, null, null, null, null, null, null, null, contextPaperIds,
                    contextNote);
        }
        String contextJson = regenerateContext == null ? null : JsonUtils.toJson(regenerateContext);
        String agentType = regenerateContext != null && regenerateContext.selectionText() != null
                ? IntentDetector.SELECTION_ASK : null;
        SendMessageResponse response = startRun(conversation, userMessage, oldMessage.getId(), userId,
                roleCode, modelProfileId, agentType, contextJson, contextNote);
        return new RegenerateResponse(response.userMessageId(), response.assistantMessageId(),
                response.runId());
    }

    /**
     * 用户显式确认后才把回答写入知识库；写入的知识默认 PENDING，仍需审核。
     */
    public KnowledgeResponse saveKnowledge(Long messageId, Long userId, String roleCode,
                                           SaveKnowledgeRequest request) {
        Message message = requireAssistantMessage(messageId, userId, roleCode);
        Conversation conversation = conversationService.requireOwned(message.getConversationId(),
                userId, roleCode);
        if (conversation.getProjectId() == null) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "当前会话未绑定项目，无法保存为知识");
        }
        String title = request == null || request.title() == null || request.title().isBlank()
                ? deriveTitle(message.getContent(), conversation.getTitle())
                : request.title().trim();
        String type = request == null ? null : request.knowledgeType();
        KnowledgeResponse knowledge = knowledgeService.createDraft(conversation.getProjectId(), userId,
                roleCode, title, message.getContent(), type, "ASSISTANT", sourcesOf(messageId));
        auditService.record(userId, "KNOWLEDGE_SAVE", "KNOWLEDGE", knowledge.id(),
                Map.of("messageId", messageId));
        return knowledge;
    }

    /**
     * 确认 Agent 的写操作：把等待确认的回答落为待审核知识，并结束 run。
     */
    public ConfirmRunResponse confirmRun(Long runId, Long userId, String roleCode) {
        AgentRun run = agentRunService.requireOwned(runId, userId);
        if (!"WAITING_USER_CONFIRMATION".equals(run.getStatus())) {
            throw new BusinessException(ResultCode.STATE_CONFLICT, "当前运行不在等待确认状态");
        }
        Message message = agentRunService.assistantMessage(runId);
        if (message == null) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "找不到待确认的回答");
        }
        Conversation conversation = conversationService.requireOwned(run.getConversationId(),
                userId, roleCode);
        if (conversation.getProjectId() == null) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "当前会话未绑定项目，无法保存为知识");
        }
        KnowledgeResponse knowledge = knowledgeService.createDraft(conversation.getProjectId(), userId,
                roleCode, deriveTitle(run.getInputText(), conversation.getTitle()), message.getContent(),
                "FINDING", "ASSISTANT", sourcesOf(message.getId()));

        Message patch = new Message();
        patch.setId(message.getId());
        patch.setStatus("COMPLETED");
        messageMapper.updateById(patch);
        agentRunService.markCompleted(runId);
        auditService.record(userId, "KNOWLEDGE_CONFIRM", "AGENT_RUN", runId,
                Map.of("knowledgeId", knowledge.id()));
        return new ConfirmRunResponse(runId, "COMPLETED", knowledge.id());
    }

    /**
     * 选区提问：由阅读器发起，与助手页共用同一会话、消息与运行记录，
     * 断线后可通过运行详情恢复；上下文（所选文献与页码）写入 context_json。
     */
    public SendMessageResponse startSelectionAsk(Conversation conversation, String question, Long userId,
                                                 String roleCode, Long modelProfileId, String contextJson) {
        Long effectiveProfileId = modelResolver.resolveProfileId(userId, conversation.getId(),
                conversation.getProjectId(), modelProfileId);
        RunContext parsed = JsonUtils.fromJson(contextJson, RunContext.class);
        String messageContextJson = parsed == null ? null : JsonUtils.toJson(new SelectionContext(
                parsed.selectionText(), parsed.pageFrom(), parsed.pageTo()));
        Message userMessage = insertMessage(conversation.getId(), "USER", question, "COMPLETED", null, null,
                messageContextJson);
        return startRun(conversation, userMessage, null, userId, roleCode, effectiveProfileId,
                IntentDetector.SELECTION_ASK, contextJson);
    }

    private SendMessageResponse startRun(Conversation conversation, Message userMessage,
                                         Long parentMessageId, Long userId, String roleCode,
                                         Long modelProfileId) {
        return startRun(conversation, userMessage, parentMessageId, userId, roleCode, modelProfileId,
                intentDetector.detect(userMessage.getContent()), null);
    }

    private SendMessageResponse startRun(Conversation conversation, Message userMessage,
                                         Long parentMessageId, Long userId, String roleCode,
                                         Long modelProfileId, String agentType, String contextJson) {
        return startRun(conversation, userMessage, parentMessageId, userId, roleCode, modelProfileId,
                agentType, contextJson, null);
    }

    private SendMessageResponse startRun(Conversation conversation, Message userMessage,
                                         Long parentMessageId, Long userId, String roleCode,
                                         Long modelProfileId, String agentType, String contextJson,
                                         String contextNote) {
        Message assistant = insertMessage(conversation.getId(), "ASSISTANT", "", "STREAMING", null,
                parentMessageId);
        // run.input_text 只保存用户正文；附加参考资料存入 RunContext，避免污染检索词
        String runInput = userMessage.getContent();
        String effectiveAgentType = agentType != null
                ? agentType : intentDetector.detect(userMessage.getContent());
        AgentRun run = agentRunService.createRun(conversation.getProjectId(), conversation.getId(),
                userId, effectiveAgentType, modelProfileId, runInput);
        if (contextJson != null) {
            agentRunService.saveContext(run.getId(), contextJson);
        } else if (contextNote != null) {
            RunContext context = new RunContext(null,
                    conversation.getProjectId() == null ? conversation.getPaperId() : null,
                    null, null, null, null, null, null, null, null, null, null, null, null, null,
                    null, null, null, contextNote);
            agentRunService.saveContext(run.getId(), JsonUtils.toJson(context));
        }

        Message patch = new Message();
        patch.setId(assistant.getId());
        patch.setAgentRunId(run.getId());
        messageMapper.updateById(patch);

        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("agentType", effectiveAgentType);
        detail.put("conversationId", conversation.getId());
        if (modelProfileId != null) {
            detail.put("modelProfileId", modelProfileId);
        }
        auditService.record(userId, "AGENT_RUN_START", "AGENT_RUN", run.getId(), detail);

        updateConversation(conversation, userMessage.getContent(), userId);
        agentExecutor.execute(() -> orchestrator.execute(run.getId(), roleCode));
        return new SendMessageResponse(userMessage.getId(), assistant.getId(), run.getId());
    }

    /** 解析并校验本轮聚焦论文：优先结构化 ID，兼容历史 contextNote 中的「文献 #34」 */
    private List<Long> resolveContextPaperIds(Conversation conversation, Long userId, String roleCode,
                                              List<Long> requested, String contextNote) {
        LinkedHashSet<Long> ids = new LinkedHashSet<>();
        if (requested != null) {
            requested.stream().filter(Objects::nonNull).filter(id -> id > 0).forEach(ids::add);
        }
        if (ids.isEmpty() && contextNote != null) {
            ids.addAll(parseContextPaperIds(contextNote));
        }
        if (ids.isEmpty() && conversation.getPaperId() != null) {
            ids.add(conversation.getPaperId());
        }
        List<Long> valid = new ArrayList<>();
        for (Long id : ids) {
            if (valid.size() >= MAX_CONTEXT_PAPERS) {
                break;
            }
            if (paperService.canAccess(id, userId, roleCode)) {
                valid.add(id);
            }
        }
        return valid;
    }

    private List<Long> parseContextPaperIds(String contextNote) {
        List<Long> ids = new ArrayList<>();
        Matcher matcher = CONTEXT_NOTE_PAPER_PATTERN.matcher(contextNote);
        while (matcher.find()) {
            try {
                long id = Long.parseLong(matcher.group(1));
                if (id > 0 && !ids.contains(id)) {
                    ids.add(id);
                }
            } catch (NumberFormatException ignored) {
                // 忽略异常编号
            }
        }
        return ids;
    }

    private Message insertMessage(Long conversationId, String role, String content, String status,
                                  Long agentRunId, Long parentMessageId) {
        return insertMessage(conversationId, role, content, status, agentRunId, parentMessageId, null);
    }

    private Message insertMessage(Long conversationId, String role, String content, String status,
                                  Long agentRunId, Long parentMessageId, String contextJson) {
        Message message = new Message();
        message.setConversationId(conversationId);
        message.setRole(role);
        message.setContent(content);
        message.setStatus(status);
        message.setAgentRunId(agentRunId);
        message.setParentMessageId(parentMessageId);
        message.setContextJson(contextJson);
        messageMapper.insert(message);
        return message;
    }

    /** 选区上下文校验：仅论文会话允许附带，且文本与页码需合法 */
    private SelectionContext normalizeSelection(Conversation conversation, SelectionContext selection) {
        if (selection == null) {
            return null;
        }
        if (conversation.getPaperId() == null) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "当前会话未绑定论文，无法附带选区上下文");
        }
        String text = selection.text() == null ? "" : selection.text().trim();
        if (text.isEmpty()) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "选区文本不能为空");
        }
        if (text.length() > MAX_SELECTION_CHARS) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "选区文本不能超过 4000 个字符");
        }
        Integer pageFrom = selection.pageFrom() == null || selection.pageFrom() < 1 ? null : selection.pageFrom();
        Integer pageTo = selection.pageTo() == null ? pageFrom : selection.pageTo();
        if (pageFrom != null && pageTo != null && pageTo < pageFrom) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "选区结束页不能小于起始页");
        }
        return new SelectionContext(text, pageFrom, pageTo);
    }

    private void updateConversation(Conversation conversation, String content, Long userId) {
        Conversation current = conversationMapper.selectById(conversation.getId());
        int count = current == null || current.getMessageCount() == null ? 0 : current.getMessageCount();
        Conversation patch = new Conversation();
        patch.setId(conversation.getId());
        patch.setMessageCount(count + 2);
        patch.setLastMessageAt(LocalDateTime.now());
        patch.setUpdatedBy(userId);
        if (current != null && (current.getTitle() == null || current.getTitle().isBlank()
                || "新会话".equals(current.getTitle()))) {
            patch.setTitle(deriveTitle(content, null));
        }
        conversationMapper.updateById(patch);
    }

    private Message requireAssistantMessage(Long messageId, Long userId, String roleCode) {
        Message message = messageMapper.selectById(messageId);
        if (message == null || (message.getDeleted() != null && message.getDeleted() != 0L)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "消息不存在或已删除");
        }
        if (!"ASSISTANT".equals(message.getRole())) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "只能对助手回答执行该操作");
        }
        conversationService.requireOwned(message.getConversationId(), userId, roleCode);
        return message;
    }

    private Message findUserMessage(Message assistant) {
        if (assistant.getParentMessageId() != null) {
            Message parent = messageMapper.selectById(assistant.getParentMessageId());
            if (parent != null && "USER".equals(parent.getRole())) {
                return parent;
            }
        }
        List<Message> users = messageMapper.selectList(new LambdaQueryWrapper<Message>()
                .eq(Message::getConversationId, assistant.getConversationId())
                .eq(Message::getRole, "USER")
                .eq(Message::getDeleted, 0L)
                .lt(Message::getId, assistant.getId())
                .orderByDesc(Message::getId)
                .last("LIMIT 1"));
        return users.isEmpty() ? null : users.get(0);
    }

    private List<KnowledgeSourceInput> sourcesOf(Long messageId) {
        return citationService.listByMessage(messageId).stream()
                .map(citation -> new KnowledgeSourceInput(citation.paperId(), citation.chunkId(),
                        citation.pageNumber(), null, null, citation.evidenceText()))
                .toList();
    }

    private String deriveTitle(String content, String fallback) {
        String text = content == null ? "" : content.trim();
        int lineBreak = text.indexOf('\n');
        if (lineBreak > 0) {
            text = text.substring(0, lineBreak).trim();
        }
        if (text.isEmpty()) {
            text = fallback == null || fallback.isBlank() ? "对话知识" : fallback;
        }
        return text.length() > TITLE_MAX_CHARS ? text.substring(0, TITLE_MAX_CHARS) : text;
    }
}
