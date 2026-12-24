package com.researchos.agent.document;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.researchos.agent.AgentRun;
import com.researchos.agent.AgentRunService;
import com.researchos.agent.document.dto.DocumentActionRequest;
import com.researchos.agent.document.dto.DocumentActionResponse;
import com.researchos.agent.dto.RunContext;
import com.researchos.audit.AuditService;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.common.util.JsonUtils;
import com.researchos.conversation.ChatService;
import com.researchos.conversation.Conversation;
import com.researchos.conversation.ConversationService;
import com.researchos.conversation.dto.CreateConversationRequest;
import com.researchos.conversation.dto.ConversationResponse;
import com.researchos.conversation.dto.SendMessageResponse;
import com.researchos.glossary.GlossaryService;
import com.researchos.literature.Paper;
import com.researchos.literature.PaperSummary;
import com.researchos.literature.ProjectPaper;
import com.researchos.literature.mapper.PaperMapper;
import com.researchos.literature.mapper.PaperSummaryMapper;
import com.researchos.literature.mapper.ProjectPaperMapper;
import com.researchos.model.EffectiveModelResolver;
import com.researchos.project.ProjectAccessGuard;
import com.researchos.task.TaskRecord;
import com.researchos.task.TaskService;
import com.researchos.translation.DocumentTranslationService;
import com.researchos.translation.dto.TranslationStartResult;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 文档动作用例：解析并校验文档动作请求，落到会话与运行记录。
 * 选区提问走同步运行（SSE）；总结全文转后台任务并支持同参数缓存。
 * 翻译与收集链接在后续切片开放。
 */
@Service
public class DocumentActionService {

    public static final String SELECTION_ASK = "SELECTION_ASK";
    public static final String SUMMARIZE = "SUMMARIZE";
    public static final String TRANSLATE = "TRANSLATE";
    public static final String COLLECT_LINKS = "COLLECT_LINKS";
    private static final Set<String> OPEN_ACTIONS =
            Set.of(SELECTION_ASK, SUMMARIZE, TRANSLATE, COLLECT_LINKS);
    private static final String SUMMARY_AGENT_TYPE = "DOCUMENT_SUMMARY";
    private static final String LINKS_AGENT_TYPE = "DOCUMENT_LINKS";
    private static final String SUMMARY_INPUT = "总结全文";
    private static final String LINKS_INPUT = "收集文献内链接";
    private static final int MAX_SELECTION_CHARS = 4000;
    private static final int TITLE_PREVIEW = 24;
    private static final String DEFAULT_QUESTION = "请解释这段选中文本的含义、作用与在全文中的定位。";

    private final ProjectAccessGuard accessGuard;
    private final ProjectPaperMapper projectPaperMapper;
    private final ConversationService conversationService;
    private final ChatService chatService;
    private final AuditService auditService;
    private final PaperMapper paperMapper;
    private final PaperSummaryMapper paperSummaryMapper;
    private final TaskService taskService;
    private final AgentRunService agentRunService;
    private final GlossaryService glossaryService;
    private final DocumentTranslationService translationService;
    private final EffectiveModelResolver modelResolver;

    public DocumentActionService(ProjectAccessGuard accessGuard, ProjectPaperMapper projectPaperMapper,
                                 ConversationService conversationService, ChatService chatService,
                                 AuditService auditService, PaperMapper paperMapper,
                                 PaperSummaryMapper paperSummaryMapper, TaskService taskService,
                                 AgentRunService agentRunService, GlossaryService glossaryService,
                                 DocumentTranslationService translationService,
                                 EffectiveModelResolver modelResolver) {
        this.accessGuard = accessGuard;
        this.projectPaperMapper = projectPaperMapper;
        this.conversationService = conversationService;
        this.chatService = chatService;
        this.auditService = auditService;
        this.paperMapper = paperMapper;
        this.paperSummaryMapper = paperSummaryMapper;
        this.taskService = taskService;
        this.agentRunService = agentRunService;
        this.glossaryService = glossaryService;
        this.translationService = translationService;
        this.modelResolver = modelResolver;
    }

    public DocumentActionResponse execute(Long userId, String roleCode, DocumentActionRequest request) {
        accessGuard.require(request.projectId(), userId, roleCode);
        requirePaperInProject(request.projectId(), request.paperId());
        String action = normalizeAction(request.action());
        if (SUMMARIZE.equals(action)) {
            return summarize(request, userId);
        }
        if (TRANSLATE.equals(action)) {
            return translate(request, userId, roleCode);
        }
        if (COLLECT_LINKS.equals(action)) {
            return collectLinks(request, userId);
        }

        DocumentActionRequest.Selection selection = request.selection();
        validateSelection(selection);

        Integer pageFrom = selection.pageFrom();
        Integer pageTo = selection.pageTo() == null ? pageFrom : selection.pageTo();
        Conversation conversation = resolveConversation(request, userId, roleCode, selection.text());
        String question = resolveQuestion(request.question());
        RunContext context = new RunContext(null, request.paperId(), pageFrom, pageTo,
                selection.text().trim(), null, null, null, null, null, null, null,
                selection.paragraphIndex(), selection.charOffset(), selection.titlePath(), null, null);
        SendMessageResponse message = chatService.startSelectionAsk(conversation, question, userId,
                roleCode, request.modelProfileId(), JsonUtils.toJson(context));

        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("projectId", request.projectId());
        detail.put("paperId", request.paperId());
        detail.put("action", action);
        detail.put("pageFrom", pageFrom);
        detail.put("pageTo", pageTo);
        auditService.record(userId, "DOCUMENT_ACTION", "AGENT_RUN", message.runId(), detail);
        return new DocumentActionResponse(message.runId(), null, "RUNNING", false, false, null);
    }

    /**
     * 总结全文：同文献且术语表版本未变时直接复用已有摘要；
     * 否则创建后台摘要任务与运行记录，完成后由产物回写服务通知用户。
     */
    private DocumentActionResponse summarize(DocumentActionRequest request, Long userId) {
        Paper paper = paperMapper.selectById(request.paperId());
        if (paper == null || (paper.getDeleted() != null && paper.getDeleted() != 0L)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "文献不存在或已删除");
        }
        if (!"COMPLETED".equals(paper.getParseStatus())) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                    "文献尚未解析完成，暂不能生成摘要");
        }
        int glossaryVersion = glossaryService.versionOf(request.projectId());
        Long modelProfileId = modelResolver.resolveProfileId(userId, null, request.projectId(),
                request.modelProfileId());
        PaperSummary cached = latestSummary(request.paperId(), glossaryVersion, modelProfileId);
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("projectId", request.projectId());
        detail.put("paperId", request.paperId());
        detail.put("action", SUMMARIZE);
        detail.put("glossaryVersion", glossaryVersion);
        if (modelProfileId != null) {
            detail.put("modelProfileId", modelProfileId);
        }
        if (cached != null) {
            detail.put("cached", true);
            detail.put("artifactId", cached.getId());
            auditService.record(userId, "DOCUMENT_ACTION", "PAPER_SUMMARY", cached.getId(), detail);
            return new DocumentActionResponse(null, null, "COMPLETED", false, true, cached.getId());
        }

        TaskRecord task = taskService.createSummaryTask(userId, request.projectId(), request.paperId(),
                modelProfileId);
        AgentRun run = agentRunService.createRun(request.projectId(), null, userId, SUMMARY_AGENT_TYPE,
                modelProfileId, SUMMARY_INPUT);
        agentRunService.bindTask(run.getId(), task.getId());
        RunContext context = new RunContext(null, request.paperId(), null, null, null, task.getId(),
                null, glossaryVersion, null, null, null, null, null, null, null, null, null);
        agentRunService.saveContext(run.getId(), JsonUtils.toJson(context));
        agentRunService.markRunning(run.getId(), "TASK_QUEUED");
        detail.put("taskId", task.getId());
        detail.put("cached", false);
        auditService.record(userId, "DOCUMENT_ACTION", "AGENT_RUN", run.getId(), detail);
        return new DocumentActionResponse(run.getId(), task.getId(), task.getStatus(), false, false,
                null);
    }

    /**
     * 缓存判定：同文献、结构化摘要、已完成、术语表版本与模型快照一致。
     * 换模型后必须重新生成，避免复用另一模型产出的摘要。
     */
    private PaperSummary latestSummary(Long paperId, int glossaryVersion, Long modelProfileId) {
        LambdaQueryWrapper<PaperSummary> wrapper = new LambdaQueryWrapper<PaperSummary>()
                .eq(PaperSummary::getPaperId, paperId)
                .eq(PaperSummary::getSummaryType, "STRUCTURED")
                .eq(PaperSummary::getStatus, "COMPLETED")
                .eq(PaperSummary::getGlossaryVersion, glossaryVersion)
                .eq(PaperSummary::getDeleted, 0L);
        if (modelProfileId == null) {
            wrapper.isNull(PaperSummary::getModelProfileId);
        } else {
            wrapper.eq(PaperSummary::getModelProfileId, modelProfileId);
        }
        List<PaperSummary> rows = paperSummaryMapper.selectList(
                wrapper.orderByDesc(PaperSummary::getVersion).last("LIMIT 1"));
        return rows.isEmpty() ? null : rows.get(0);
    }

    /**
     * 全文翻译：委托翻译服务处理缓存、模型签名与断点续译，
     * 这里只负责统一回执与审计。
     */
    private DocumentActionResponse translate(DocumentActionRequest request, Long userId,
                                             String roleCode) {
        String targetLang = request.targetLang() == null ? "" : request.targetLang().trim();
        if (targetLang.isEmpty()) {
            throw new BusinessException(ResultCode.PARAM_VALIDATION_FAILED, "请选择目标语言");
        }
        Long modelProfileId = modelResolver.resolveProfileId(userId, null, request.projectId(),
                request.modelProfileId());
        TranslationStartResult result = translationService.start(request.projectId(),
                request.paperId(), targetLang, modelProfileId, userId, roleCode);
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("projectId", request.projectId());
        detail.put("paperId", request.paperId());
        detail.put("action", TRANSLATE);
        detail.put("targetLang", targetLang);
        detail.put("translationId", result.translationId());
        detail.put("cached", result.cached());
        if (modelProfileId != null) {
            detail.put("modelProfileId", modelProfileId);
        }
        if (result.cached()) {
            auditService.record(userId, "DOCUMENT_ACTION", "PAPER_TRANSLATION",
                    result.translationId(), detail);
        } else {
            auditService.record(userId, "DOCUMENT_ACTION", "AGENT_RUN", result.runId(), detail);
        }
        return new DocumentActionResponse(result.runId(), result.taskId(),
                result.cached() ? "COMPLETED" : result.status(), false, result.cached(),
                result.translationId());
    }

    /**
     * 收集链接：后台任务，仅从文献内提取；重复收集由唯一键去重。
     */
    private DocumentActionResponse collectLinks(DocumentActionRequest request, Long userId) {
        Long modelProfileId = modelResolver.resolveProfileId(userId, null, request.projectId(),
                request.modelProfileId());
        TaskRecord task = taskService.createLinkTask(userId, request.projectId(),
                request.paperId(), modelProfileId);
        AgentRun run = agentRunService.createRun(request.projectId(), null, userId,
                LINKS_AGENT_TYPE, modelProfileId, LINKS_INPUT);
        agentRunService.bindTask(run.getId(), task.getId());
        RunContext context = new RunContext(null, request.paperId(), null, null, null,
                task.getId(), null, null, null, null, null, null, null, null, null, null, null);
        agentRunService.saveContext(run.getId(), JsonUtils.toJson(context));
        agentRunService.markRunning(run.getId(), "TASK_QUEUED");
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("projectId", request.projectId());
        detail.put("paperId", request.paperId());
        detail.put("action", COLLECT_LINKS);
        detail.put("taskId", task.getId());
        auditService.record(userId, "DOCUMENT_ACTION", "AGENT_RUN", run.getId(), detail);
        return new DocumentActionResponse(run.getId(), task.getId(), task.getStatus(), false,
                false, null);
    }

    /**
     * 选区校验：空或超长返回 40001。
     * DOCX 选区必须带段落序号（标题路径与字符偏移可选），PDF 选区必须带合法页码区间。
     */
    public static void validateSelection(DocumentActionRequest.Selection selection) {
        if (selection == null) {
            throw new BusinessException(ResultCode.PARAM_VALIDATION_FAILED, "请先选中文本");
        }
        String text = selection.text() == null ? "" : selection.text().trim();
        if (text.isEmpty()) {
            throw new BusinessException(ResultCode.PARAM_VALIDATION_FAILED, "选中文本不能为空");
        }
        if (text.length() > MAX_SELECTION_CHARS) {
            throw new BusinessException(ResultCode.PARAM_VALIDATION_FAILED,
                    "选中文本不能超过 4000 个字符");
        }
        if (selection.paragraphIndex() != null) {
            if (selection.paragraphIndex() < 1) {
                throw new BusinessException(ResultCode.PARAM_VALIDATION_FAILED, "段落序号不合法");
            }
            if (selection.charOffset() != null && selection.charOffset() < 0) {
                throw new BusinessException(ResultCode.PARAM_VALIDATION_FAILED, "字符偏移不合法");
            }
            return;
        }
        if (selection.pageFrom() == null || selection.pageFrom() < 1) {
            throw new BusinessException(ResultCode.PARAM_VALIDATION_FAILED, "缺少选区页码");
        }
        if (selection.pageTo() != null && selection.pageTo() < selection.pageFrom()) {
            throw new BusinessException(ResultCode.PARAM_VALIDATION_FAILED, "页码区间不合法");
        }
    }

    private String normalizeAction(String action) {
        String upper = action == null ? "" : action.trim().toUpperCase();
        if (!OPEN_ACTIONS.contains(upper)) {
            throw new BusinessException(ResultCode.PARAM_VALIDATION_FAILED,
                    "不支持的文档动作，当前支持选区提问、总结全文、全文翻译与收集链接");
        }
        return upper;
    }

    private void requirePaperInProject(Long projectId, Long paperId) {
        Long count = projectPaperMapper.selectCount(new LambdaQueryWrapper<ProjectPaper>()
                .eq(ProjectPaper::getProjectId, projectId)
                .eq(ProjectPaper::getPaperId, paperId)
                .eq(ProjectPaper::getDeleted, 0L));
        if (count == null || count == 0) {
            throw new BusinessException(ResultCode.FORBIDDEN, "文献不属于当前项目");
        }
    }

    /** 未传会话时新建一个绑定当前项目的会话，助手页可直接看到本次选区提问 */
    private Conversation resolveConversation(DocumentActionRequest request, Long userId, String roleCode,
                                             String selectionText) {
        if (request.conversationId() != null) {
            Conversation conversation = conversationService.requireOwned(request.conversationId(),
                    userId, roleCode);
            if (conversation.getProjectId() == null
                    || !conversation.getProjectId().equals(request.projectId())) {
                throw new BusinessException(ResultCode.FORBIDDEN, "会话不属于当前项目");
            }
            return conversation;
        }
        String title = deriveTitle(selectionText);
        ConversationResponse created = conversationService.create(userId, roleCode,
                new CreateConversationRequest(request.projectId(), request.paperId(), title, null));
        return conversationService.requireOwned(created.id(), userId, roleCode);
    }

    private String resolveQuestion(String question) {
        String text = question == null ? "" : question.trim();
        return text.isEmpty() ? DEFAULT_QUESTION : text;
    }

    private String deriveTitle(String selectionText) {
        String flat = selectionText.replaceAll("\\s+", " ").trim();
        String preview = flat.length() > TITLE_PREVIEW ? flat.substring(0, TITLE_PREVIEW) : flat;
        return "选区提问：" + preview;
    }
}
