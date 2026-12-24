package com.researchos.literature.extraction;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.researchos.audit.AuditService;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.common.util.JsonUtils;
import com.researchos.literature.Paper;
import com.researchos.literature.PaperChunk;
import com.researchos.literature.PaperPage;
import com.researchos.literature.PaperService;
import com.researchos.literature.extraction.dto.BasicExtractionResponse;
import com.researchos.literature.extraction.mapper.PaperBasicExtractionItemMapper;
import com.researchos.literature.extraction.mapper.PaperBasicExtractionMapper;
import com.researchos.literature.mapper.PaperChunkMapper;
import com.researchos.literature.mapper.PaperMapper;
import com.researchos.literature.mapper.PaperPageMapper;
import com.researchos.model.EffectiveModelResolver;
import com.researchos.model.PromptTemplates;
import com.researchos.observability.ModelCallContext;
import com.researchos.quota.QuotaService;
import com.researchos.reference.ReferencePaper;
import com.researchos.reference.mapper.ReferencePaperMapper;
import com.researchos.researchrelation.ResearchRelationService;
import com.researchos.task.TaskRecord;
import com.researchos.task.TaskService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * 关联论文基础研究信息提取（第 2 步）：
 * 1. 用户确认纳入的论文在解析完成后自动触发（也可按需手动重新触发）；
 * 2. 按 9 项固定字段提取，逐项保存提取内容、原文证据、PDF 页码、来源性质与状态
 *    （EXTRACTED / MISSING / UNCONFIRMED），不编造原文、页码与数值；
 * 3. 提取失败或解析失败时保留失败状态与原因，记录到候选文献列表；
 * 4. 复用统一模型解析、统一客户端、额度与审计；同一论文已有可用提取结果时直接复用，不重复调用模型。
 */
@Service
public class BasicExtractionService {

    private static final Logger log = LoggerFactory.getLogger(BasicExtractionService.class);

    public static final String TASK_TYPE = "BASIC_EXTRACTION";
    private static final String BUSINESS_TYPE = "BASIC_EXTRACTION";
    private static final int MAX_CONTEXT_CHARS = 18000;
    private static final int MAX_CHUNKS = 80;
    private static final int MAX_ERROR_CHARS = 1000;

    private static final String STATUS_COMPLETED = "COMPLETED";
    private static final String STATUS_PARTIAL = "PARTIAL";
    private static final String STATUS_FAILED = "FAILED";
    private static final String ITEM_EXTRACTED = "EXTRACTED";
    private static final String ITEM_MISSING = "MISSING";
    private static final String ITEM_UNCONFIRMED = "UNCONFIRMED";
    private static final String SOURCE_AUTHOR = "AUTHOR_STATEMENT";
    private static final String SOURCE_MODEL = "MODEL_INFERENCE";
    private static final String SOURCE_NONE = "NONE";
    private static final String MISSING_CONTENT = "论文未提及";

    /** 固定 9 项基础研究信息，顺序即展示顺序。 */
    private static final Map<String, String> FIELD_LABELS = new LinkedHashMap<>();

    static {
        FIELD_LABELS.put("RESEARCH_PROBLEM", "研究问题");
        FIELD_LABELS.put("CORE_METHOD", "核心研究方法");
        FIELD_LABELS.put("MODELS_ALGORITHMS", "模型、算法和关键技术");
        FIELD_LABELS.put("EXPERIMENT_DESIGN", "实验设计");
        FIELD_LABELS.put("DATASET", "数据集或实验数据");
        FIELD_LABELS.put("METRICS", "评价指标");
        FIELD_LABELS.put("RESULTS", "实验结果");
        FIELD_LABELS.put("CONCLUSION", "研究结论");
        FIELD_LABELS.put("LIMITATIONS", "研究局限");
    }

    private final PaperMapper paperMapper;
    private final PaperChunkMapper paperChunkMapper;
    private final PaperPageMapper paperPageMapper;
    private final PaperBasicExtractionMapper extractionMapper;
    private final PaperBasicExtractionItemMapper itemMapper;
    private final ReferencePaperMapper referencePaperMapper;
    private final PaperService paperService;
    private final TaskService taskService;
    private final EffectiveModelResolver modelResolver;
    private final PromptTemplates promptTemplates;
    private final QuotaService quotaService;
    private final AuditService auditService;
    private final ResearchRelationService researchRelationService;

    public BasicExtractionService(PaperMapper paperMapper, PaperChunkMapper paperChunkMapper,
                                  PaperPageMapper paperPageMapper,
                                  PaperBasicExtractionMapper extractionMapper,
                                  PaperBasicExtractionItemMapper itemMapper,
                                  ReferencePaperMapper referencePaperMapper,
                                  PaperService paperService, TaskService taskService,
                                  EffectiveModelResolver modelResolver, PromptTemplates promptTemplates,
                                  QuotaService quotaService, AuditService auditService,
                                  ResearchRelationService researchRelationService) {
        this.paperMapper = paperMapper;
        this.paperChunkMapper = paperChunkMapper;
        this.paperPageMapper = paperPageMapper;
        this.extractionMapper = extractionMapper;
        this.itemMapper = itemMapper;
        this.referencePaperMapper = referencePaperMapper;
        this.paperService = paperService;
        this.taskService = taskService;
        this.modelResolver = modelResolver;
        this.promptTemplates = promptTemplates;
        this.quotaService = quotaService;
        this.auditService = auditService;
        this.researchRelationService = researchRelationService;
    }

    // ------------------------------------------------------------------ 请求入口

    /** 手动发起（或重新发起）基础研究信息提取任务。 */
    public TaskRecord requestExtraction(Long projectId, Long paperId, Long userId, String roleCode) {
        paperService.requireAccessibleInProject(projectId, paperId, userId, roleCode);
        Long modelProfileId = modelResolver.resolveProfileId(userId, null, projectId, null);
        TaskRecord task = taskService.createBasicExtractionTask(projectId, userId, paperId, modelProfileId);
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("taskId", task.getId());
        detail.put("paperId", paperId);
        auditService.record(userId, "BASIC_EXTRACTION_REQUEST", "PAPER", paperId, detail);
        log.info("基础研究信息提取任务已请求 taskId={} projectId={} paperId={}",
                task.getId(), projectId, paperId);
        return task;
    }

    /** 查询最新一次基础研究信息提取结果；尚未提取时返回 NOT_STARTED，解析失败时返回失败原因。 */
    public BasicExtractionResponse latest(Long projectId, Long paperId, Long userId, String roleCode) {
        Paper paper = paperService.requireAccessibleInProject(projectId, paperId, userId, roleCode);
        PaperBasicExtraction latest = findLatest(projectId, paperId);
        if (latest == null) {
            if ("FAILED".equals(paper.getParseStatus())) {
                return new BasicExtractionResponse(null, projectId, paperId, STATUS_FAILED, false,
                        "论文解析失败，无法提取基础研究信息", null, null, null, List.of());
            }
            return new BasicExtractionResponse(null, projectId, paperId, "NOT_STARTED", false,
                    null, null, null, null, List.of());
        }
        List<PaperBasicExtractionItem> items = itemMapper.selectList(
                new LambdaQueryWrapper<PaperBasicExtractionItem>()
                        .eq(PaperBasicExtractionItem::getExtractionId, latest.getId())
                        .eq(PaperBasicExtractionItem::getDeleted, 0L)
                        .orderByAsc(PaperBasicExtractionItem::getSortOrder)
                        .orderByAsc(PaperBasicExtractionItem::getId));
        List<BasicExtractionResponse.Item> responses = new ArrayList<>();
        if (items != null) {
            for (PaperBasicExtractionItem item : items) {
                responses.add(new BasicExtractionResponse.Item(item.getFieldKey(), item.getFieldLabel(),
                        item.getContent(), item.getEvidenceText(), item.getPageNumber(),
                        item.getSourceKind(), item.getExtractionStatus(), item.getReason()));
            }
        }
        return new BasicExtractionResponse(latest.getId(), latest.getProjectId(), latest.getPaperId(),
                latest.getStatus(), latest.getAbstractMissing() != null && latest.getAbstractMissing() == 1,
                latest.getErrorMessage(), latest.getModelName(), latest.getExtractionVersion(),
                latest.getExtractedAt(), responses);
    }

    // ------------------------------------------------------------------ 纳入后自动触发与复用

    /**
     * 确认纳入/解析完成后调用：
     * - 论文尚未解析完成：只标记候选状态为 PENDING，等待解析完成回调；
     * - 已有可用提取记录（COMPLETED / PARTIAL）：直接复用并回填到候选记录，不重复调用模型；
     * - 最近一次提取失败：保留失败状态与原因，不自动重复扣费重试（可手动重新发起）；
     * - 尚无提取记录：创建异步基础提取任务。
     */
    public void ensureForIncludedPaper(Long projectId, Paper paper, Long userId) {
        if (projectId == null || paper == null || paper.getId() == null) {
            return;
        }
        Long paperId = paper.getId();
        Long fileId = paper.getFileId();
        if (!"COMPLETED".equals(paper.getParseStatus())) {
            updateIncludedReferenceStatus(projectId, paperId, fileId, "PENDING", null, null);
            return;
        }
        PaperBasicExtraction latest = findLatest(projectId, paperId);
        if (latest != null) {
            updateIncludedReferenceStatus(projectId, paperId, fileId, latest.getStatus(),
                    latest.getErrorMessage(), latest.getId());
            if ("COMPLETED".equals(latest.getStatus()) || "PARTIAL".equals(latest.getStatus())) {
                try {
                    researchRelationService.ensureForIncludedRelatedPaper(projectId, paperId, userId);
                } catch (RuntimeException ex) {
                    log.warn("复用已有基础提取后触发研究关系分析失败 projectId={} paperId={} error={}",
                            projectId, paperId, safeMessage(ex));
                }
            }
            return;
        }
        updateIncludedReferenceStatus(projectId, paperId, fileId, "PENDING", null, null);
        try {
            Long modelProfileId = modelResolver.resolveProfileId(userId, null, projectId, null);
            taskService.createBasicExtractionTask(projectId, userId, paperId, modelProfileId);
        } catch (RuntimeException ex) {
            log.warn("纳入后创建基础提取任务失败 projectId={} paperId={} error={}",
                    projectId, paperId, safeMessage(ex));
        }
    }

    /** 记录解析失败状态到候选文献列表，便于用户直接看到失败原因。 */
    public void markParseFailed(Long projectId, Long fileId, String error, Long userId) {
        if (projectId == null || fileId == null) {
            return;
        }
        List<ReferencePaper> rows = referencePaperMapper.selectList(new LambdaQueryWrapper<ReferencePaper>()
                .eq(ReferencePaper::getProjectId, projectId)
                .eq(ReferencePaper::getFileId, fileId)
                .eq(ReferencePaper::getIncludedStatus, "INCLUDED")
                .eq(ReferencePaper::getDeleted, 0L));
        if (rows == null || rows.isEmpty()) {
            return;
        }
        String message = truncate(error == null || error.isBlank() ? "论文解析失败，无法提取基础研究信息" : error,
                MAX_ERROR_CHARS);
        for (ReferencePaper row : rows) {
            referencePaperMapper.update(null, new UpdateWrapper<ReferencePaper>()
                    .eq("id", row.getId())
                    .eq("project_id", projectId)
                    .set("basic_extraction_status", "PARSE_FAILED")
                    .set("basic_extraction_error", message)
                    .set("updated_at", LocalDateTime.now())
                    .set("updated_by", userId));
        }
    }

    // ------------------------------------------------------------------ 任务执行

    public void execute(TaskRecord task) {
        Long projectId = task.getProjectId();
        Long paperId = task.getBusinessId();
        Long userId = task.getUserId() == null ? task.getCreatedBy() : task.getUserId();
        if (projectId == null || paperId == null) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "基础提取任务缺少项目或论文");
        }
        Paper paper = paperMapper.selectById(paperId);
        if (paper == null || (paper.getDeleted() != null && paper.getDeleted() != 0L)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "论文不存在或已删除");
        }
        if (!"COMPLETED".equals(paper.getParseStatus())) {
            String message = "FAILED".equals(paper.getParseStatus())
                    ? "论文解析失败，无法提取基础研究信息"
                    : "论文尚未解析完成，无法提取基础研究信息";
            recordFailure(projectId, paper, task, userId, message);
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, message);
        }
        boolean abstractMissing = paper.getAbstractText() == null || paper.getAbstractText().isBlank();
        String context = buildPaperContext(paper, MAX_CONTEXT_CHARS);
        if (context.isBlank()) {
            String message = "论文正文内容为空，无法提取基础研究信息（可能需要重新解析）";
            recordFailure(projectId, paper, task, userId, message);
            throw new BusinessException(ResultCode.FILE_PROCESS_FAILED, message);
        }
        List<PaperPage> pages = paperPageMapper.selectList(new LambdaQueryWrapper<PaperPage>()
                .eq(PaperPage::getPaperId, paperId)
                .eq(PaperPage::getDeleted, 0L)
                .orderByAsc(PaperPage::getPageNumber));

        EffectiveModelResolver.ResolvedModel model =
                modelResolver.resolveSnapshot(userId, task.getModelProfileId());
        String systemPrompt = promptTemplates.paperBasicExtraction();
        String userPrompt = buildUserPrompt(paper, context, abstractMissing);

        ModelCallContext.open(userId, null, task.getId(), TASK_TYPE);
        try {
            taskService.updateProgress(task.getId(), 30);
            quotaService.consume(userId, BUSINESS_TYPE, 1, "关联论文基础研究信息提取");
            String raw = model.client().complete(systemPrompt, userPrompt);
            List<ItemDraft> drafts = validateDrafts(raw, paper, pages);
            if (drafts == null) {
                String message = "模型未返回有效的基础研究信息提取结果";
                recordFailure(projectId, paper, task, userId, message);
                throw new BusinessException(ResultCode.MODEL_CALL_FAILED, message);
            }
            String status = resolveExtractionStatus(drafts);
            Long extractionId = persistSuccess(projectId, paper, task, userId, model, drafts,
                    status, abstractMissing);
            updateIncludedReferenceStatus(projectId, paperId, paper.getFileId(), status, null, extractionId);
            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("taskId", task.getId());
            detail.put("paperId", paperId);
            detail.put("extractionId", extractionId);
            detail.put("status", status);
            detail.put("abstractMissing", abstractMissing);
            detail.put("items", drafts.size());
            auditService.record(userId, "BASIC_EXTRACTION", "PAPER", paperId, detail);
            try {
                researchRelationService.onBasicExtractionPersisted(projectId, paperId, userId);
            } catch (RuntimeException ex) {
                log.warn("基础提取完成后触发研究关系分析失败 projectId={} paperId={} error={}",
                        projectId, paperId, safeMessage(ex));
            }
            log.info("基础研究信息提取完成 taskId={} paperId={} extractionId={} status={} abstractMissing={}",
                    task.getId(), paperId, extractionId, status, abstractMissing);
        } catch (BusinessException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            String message = "基础研究信息提取失败：" + safeMessage(ex);
            recordFailure(projectId, paper, task, userId, message);
            throw new BusinessException(ResultCode.MODEL_CALL_FAILED, message);
        } finally {
            ModelCallContext.clear();
        }
    }

    // ------------------------------------------------------------------ 提示词与上下文

    private String buildPaperContext(Paper paper, int maxChars) {
        List<PaperChunk> chunks = paperChunkMapper.selectList(new LambdaQueryWrapper<PaperChunk>()
                .eq(PaperChunk::getPaperId, paper.getId())
                .eq(PaperChunk::getDeleted, 0L)
                .orderByAsc(PaperChunk::getChunkIndex)
                .last("LIMIT " + MAX_CHUNKS));
        StringBuilder builder = new StringBuilder();
        int lastPage = -1;
        if (chunks != null) {
            for (PaperChunk chunk : chunks) {
                if (chunk.getPageNumber() != null && chunk.getPageNumber() != lastPage) {
                    builder.append("\n[第").append(chunk.getPageNumber()).append("页]\n");
                    lastPage = chunk.getPageNumber();
                }
                builder.append(chunk.getChunkText()).append('\n');
                if (builder.length() >= maxChars) {
                    break;
                }
            }
        }
        if (builder.length() > maxChars) {
            return builder.substring(0, maxChars);
        }
        return builder.toString();
    }

    private String buildUserPrompt(Paper paper, String context, boolean abstractMissing) {
        StringBuilder prompt = new StringBuilder();
        prompt.append("【论文元数据】\n");
        prompt.append("标题：").append(safeText(paper.getTitle(), "未提供")).append('\n');
        prompt.append("作者：").append(safeText(paper.getAuthors(), "未提供")).append('\n');
        prompt.append("年份：").append(paper.getPublicationYear() == null ? "未提供" : paper.getPublicationYear())
                .append('\n');
        if (abstractMissing) {
            prompt.append("摘要：摘要缺失（请仅依据正文提取，不得虚构摘要内容）\n");
        } else {
            prompt.append("摘要：").append(truncate(paper.getAbstractText(), 1800)).append('\n');
        }
        prompt.append("关键词：").append(safeText(paper.getKeywords(), "未提供")).append('\n');
        prompt.append("总页数：").append(paper.getPageCount() == null ? "未提供" : paper.getPageCount()).append('\n');
        prompt.append("\n【论文正文（带物理页标记，可能因长度限制仅包含部分页面）】\n");
        prompt.append(context).append('\n');
        prompt.append("\n请严格按系统要求输出包含 9 个固定 fieldKey 的 JSON 对象。")
                .append("每条需分别给出提取内容、原文证据 evidenceText、页码 pageNumber、来源性质 sourceKind、")
                .append("提取状态 extractionStatus 与必要说明 reason；论文未提及的字段写“论文未提及”并标记 MISSING。");
        return prompt.toString();
    }

    // ------------------------------------------------------------------ 校验与落库

    /**
     * 解析模型输出并做服务端结构校验：页码越界、缺少证据、模型归纳伪装作者陈述等都会被降级为 UNCONFIRMED，
     * 无法在对应页码正文中找到的“原文证据”会清除页码并标记待确认，避免伪造精确定位。
     */
    private List<ItemDraft> validateDrafts(String raw, Paper paper, List<PaperPage> pages) {
        Map<String, Object> root = parseMap(raw);
        if (root == null) {
            return null;
        }
        Object rawItems = root.get("items");
        if (!(rawItems instanceof List<?> list)) {
            return null;
        }
        Map<String, Map<?, ?>> byKey = new LinkedHashMap<>();
        for (Object element : list) {
            if (element instanceof Map<?, ?> item) {
                String key = upper(text(item.get("fieldKey")));
                if (key != null && FIELD_LABELS.containsKey(key)) {
                    byKey.putIfAbsent(key, item);
                }
            }
        }
        if (byKey.isEmpty()) {
            return null;
        }
        Map<Integer, String> normalizedPageTexts = new LinkedHashMap<>();
        if (pages != null) {
            for (PaperPage page : pages) {
                if (page.getPageNumber() != null && page.getPageText() != null) {
                    normalizedPageTexts.put(page.getPageNumber(), normalizeForMatch(page.getPageText()));
                }
            }
        }
        Integer pageCount = paper.getPageCount() != null && paper.getPageCount() > 0
                ? paper.getPageCount() : null;

        List<ItemDraft> drafts = new ArrayList<>();
        for (Map.Entry<String, String> entry : FIELD_LABELS.entrySet()) {
            String fieldKey = entry.getKey();
            String fieldLabel = entry.getValue();
            Map<?, ?> rawItem = byKey.get(fieldKey);
            ItemDraft draft = new ItemDraft(fieldKey, fieldLabel);
            if (rawItem == null) {
                fillMissing(draft);
                drafts.add(draft);
                continue;
            }
            String content = trimToNull(text(rawItem.get("content")));
            String status = upper(text(rawItem.get("extractionStatus")));
            String sourceKind = upper(text(rawItem.get("sourceKind")));
            String evidence = trimToNull(text(rawItem.get("evidenceText")));
            Integer pageNumber = intValue(rawItem.get("pageNumber"));
            String reason = trimToNull(text(rawItem.get("reason")));

            if (content == null || ITEM_MISSING.equals(status)
                    || MISSING_CONTENT.equals(content) || "未提及".equals(content)) {
                fillMissing(draft);
                drafts.add(draft);
                continue;
            }
            if (!ITEM_EXTRACTED.equals(status) && !ITEM_UNCONFIRMED.equals(status)) {
                status = ITEM_UNCONFIRMED;
            }
            if (sourceKind == null || !(SOURCE_AUTHOR.equals(sourceKind) || SOURCE_MODEL.equals(sourceKind)
                    || SOURCE_NONE.equals(sourceKind))) {
                if (ITEM_EXTRACTED.equals(status)) {
                    sourceKind = SOURCE_AUTHOR;
                } else if (SOURCE_NONE.equals(sourceKind)) {
                    sourceKind = SOURCE_MODEL;
                } else {
                    sourceKind = ITEM_EXTRACTED.equals(status) ? SOURCE_AUTHOR : SOURCE_MODEL;
                }
            }
            if (SOURCE_MODEL.equals(sourceKind) && ITEM_EXTRACTED.equals(status)) {
                status = ITEM_UNCONFIRMED;
                reason = appendReason(reason, "模型归纳内容，非作者明确陈述，需人工确认");
            }
            if (pageNumber != null && (pageNumber < 1 || (pageCount != null && pageNumber > pageCount))) {
                pageNumber = null;
                status = ITEM_UNCONFIRMED;
                reason = appendReason(reason, "页码超出论文有效范围，已清除页码并标记待确认");
            }
            if (ITEM_EXTRACTED.equals(status)) {
                if (evidence == null || pageNumber == null) {
                    status = ITEM_UNCONFIRMED;
                    reason = appendReason(reason, "缺少原文证据或页码，已标记待确认");
                } else {
                    String normalizedEvidence = normalizeForMatch(evidence);
                    if (normalizedEvidence.isEmpty()) {
                        status = ITEM_UNCONFIRMED;
                        pageNumber = null;
                        reason = appendReason(reason, "原文证据为空，无法定位页码");
                    } else if (normalizedEvidence.length() < 4) {
                        status = ITEM_UNCONFIRMED;
                        reason = appendReason(reason, "原文证据片段过短，无法校验页码，请人工确认");
                    } else if (pageMatches(normalizedPageTexts, pageNumber, normalizedEvidence)) {
                        // 校验通过：证据与页码一致
                    } else {
                        Integer locatedPage = locatePage(normalizedPageTexts, normalizedEvidence);
                        if (locatedPage != null) {
                            pageNumber = locatedPage;
                        } else {
                            pageNumber = null;
                            status = ITEM_UNCONFIRMED;
                            reason = appendReason(reason, "原文证据未能与论文对应页码精确匹配，已清除页码并标记待确认");
                        }
                    }
                }
            } else {
                // UNCONFIRMED：尽量保留可用证据与页码，但不伪造页码
                String normalizedEvidence = evidence == null ? "" : normalizeForMatch(evidence);
                if (pageNumber != null && !pageMatches(normalizedPageTexts, pageNumber, normalizedEvidence)) {
                    pageNumber = locatePage(normalizedPageTexts, normalizedEvidence);
                }
                if (reason == null) {
                    reason = "证据不足或需人工确认";
                }
            }
            draft.content = content;
            draft.evidenceText = evidence;
            draft.pageNumber = pageNumber;
            draft.sourceKind = sourceKind;
            draft.extractionStatus = status;
            draft.reason = reason;
            drafts.add(draft);
        }
        return drafts;
    }

    private boolean pageMatches(Map<Integer, String> normalizedPageTexts, Integer pageNumber, String normalizedEvidence) {
        if (pageNumber == null || normalizedEvidence == null || normalizedEvidence.isEmpty()) {
            return false;
        }
        String pageText = normalizedPageTexts.get(pageNumber);
        return pageText != null && pageText.contains(normalizedEvidence);
    }

    private Integer locatePage(Map<Integer, String> normalizedPageTexts, String normalizedEvidence) {
        if (normalizedEvidence == null || normalizedEvidence.length() < 4) {
            return null;
        }
        for (Map.Entry<Integer, String> entry : normalizedPageTexts.entrySet()) {
            if (entry.getValue() != null && entry.getValue().contains(normalizedEvidence)) {
                return entry.getKey();
            }
        }
        return null;
    }

    private void fillMissing(ItemDraft draft) {
        draft.content = MISSING_CONTENT;
        draft.evidenceText = null;
        draft.pageNumber = null;
        draft.sourceKind = SOURCE_NONE;
        draft.extractionStatus = ITEM_MISSING;
        draft.reason = null;
    }

    private String resolveExtractionStatus(List<ItemDraft> drafts) {
        boolean hasExtracted = drafts.stream().anyMatch(d -> ITEM_EXTRACTED.equals(d.extractionStatus));
        boolean hasUnconfirmed = drafts.stream().anyMatch(d -> ITEM_UNCONFIRMED.equals(d.extractionStatus));
        if (!hasExtracted) {
            return STATUS_PARTIAL;
        }
        return hasUnconfirmed ? STATUS_PARTIAL : STATUS_COMPLETED;
    }

    private Long persistSuccess(Long projectId, Paper paper, TaskRecord task, Long userId,
                                EffectiveModelResolver.ResolvedModel model, List<ItemDraft> drafts,
                                String status, boolean abstractMissing) {
        LocalDateTime now = LocalDateTime.now();
        int nextVersion = nextVersion(projectId, paper.getId());
        PaperBasicExtraction extraction = new PaperBasicExtraction();
        extraction.setProjectId(projectId);
        extraction.setPaperId(paper.getId());
        extraction.setCorePaperId(paper.getId());
        extraction.setExtractionVersion(nextVersion);
        extraction.setStatus(status);
        extraction.setAbstractMissing(abstractMissing ? 1 : 0);
        extraction.setModelName(model.modelName());
        extraction.setModelProfileId(model.profileId());
        extraction.setTaskId(task.getId());
        extraction.setExtractedAt(now);
        extraction.setCreatedBy(userId);
        extraction.setUpdatedBy(userId);
        extraction.setDeleted(0L);
        extractionMapper.insert(extraction);

        int order = 0;
        for (ItemDraft draft : drafts) {
            PaperBasicExtractionItem item = new PaperBasicExtractionItem();
            item.setExtractionId(extraction.getId());
            item.setProjectId(projectId);
            item.setPaperId(paper.getId());
            item.setFieldKey(draft.fieldKey);
            item.setFieldLabel(draft.fieldLabel);
            item.setContent(truncate(draft.content, 6000));
            item.setEvidenceText(truncate(draft.evidenceText, 4000));
            item.setPageNumber(draft.pageNumber);
            item.setSourceKind(draft.sourceKind);
            item.setExtractionStatus(draft.extractionStatus);
            item.setReason(truncate(draft.reason, 500));
            item.setSortOrder(order++);
            item.setDeleted(0L);
            itemMapper.insert(item);
        }
        return extraction.getId();
    }

    private void recordFailure(Long projectId, Paper paper, TaskRecord task, Long userId, String message) {
        String safeMessage = truncate(message == null || message.isBlank() ? "基础研究信息提取失败" : message,
                MAX_ERROR_CHARS);
        try {
            Long paperId = paper.getId();
            LocalDateTime now = LocalDateTime.now();
            PaperBasicExtraction extraction = new PaperBasicExtraction();
            extraction.setProjectId(projectId);
            extraction.setPaperId(paperId);
            extraction.setCorePaperId(paperId);
            extraction.setExtractionVersion(nextVersion(projectId, paperId));
            extraction.setStatus(STATUS_FAILED);
            extraction.setAbstractMissing(paper.getAbstractText() == null || paper.getAbstractText().isBlank() ? 1 : 0);
            extraction.setErrorMessage(safeMessage);
            extraction.setTaskId(task == null ? null : task.getId());
            extraction.setExtractedAt(now);
            extraction.setCreatedBy(userId);
            extraction.setUpdatedBy(userId);
            extraction.setDeleted(0L);
            extractionMapper.insert(extraction);
            updateIncludedReferenceStatus(projectId, paperId, paper.getFileId(), STATUS_FAILED, safeMessage,
                    extraction.getId());
        } catch (RuntimeException ex) {
            log.warn("记录基础提取失败状态异常 projectId={} paperId={} error={}", projectId,
                    paper == null ? null : paper.getId(), safeMessage(ex));
        }
    }

    private void updateIncludedReferenceStatus(Long projectId, Long paperId, Long fileId,
                                               String status, String error, Long extractionId) {
        if (projectId == null || paperId == null) {
            return;
        }
        UpdateWrapper<ReferencePaper> wrapper = new UpdateWrapper<ReferencePaper>()
                .eq("project_id", projectId)
                .eq("included_status", "INCLUDED")
                .eq("deleted", 0L)
                .and(w -> {
                    w.eq("included_paper_id", paperId);
                    if (fileId != null) {
                        w.or().eq("file_id", fileId);
                    }
                })
                .set("basic_extraction_status", status)
                .set("basic_extraction_error", truncate(error, MAX_ERROR_CHARS))
                .set("basic_extraction_id", extractionId)
                .set("updated_at", LocalDateTime.now());
        referencePaperMapper.update(null, wrapper);
    }

    private int nextVersion(Long projectId, Long paperId) {
        List<PaperBasicExtraction> latest = extractionMapper.selectList(
                new LambdaQueryWrapper<PaperBasicExtraction>()
                        .eq(PaperBasicExtraction::getProjectId, projectId)
                        .eq(PaperBasicExtraction::getPaperId, paperId)
                        .eq(PaperBasicExtraction::getDeleted, 0L)
                        .orderByDesc(PaperBasicExtraction::getExtractionVersion)
                        .orderByDesc(PaperBasicExtraction::getId)
                        .last("LIMIT 1"));
        if (latest == null || latest.isEmpty() || latest.get(0).getExtractionVersion() == null) {
            return 1;
        }
        return latest.get(0).getExtractionVersion() + 1;
    }

    private PaperBasicExtraction findLatest(Long projectId, Long paperId) {
        List<PaperBasicExtraction> rows = extractionMapper.selectList(
                new LambdaQueryWrapper<PaperBasicExtraction>()
                        .eq(PaperBasicExtraction::getProjectId, projectId)
                        .eq(PaperBasicExtraction::getPaperId, paperId)
                        .eq(PaperBasicExtraction::getDeleted, 0L)
                        .orderByDesc(PaperBasicExtraction::getExtractionVersion)
                        .orderByDesc(PaperBasicExtraction::getId)
                        .last("LIMIT 1"));
        return rows == null || rows.isEmpty() ? null : rows.get(0);
    }

    // ------------------------------------------------------------------ 解析与文本工具

    private Map<String, Object> parseMap(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        int start = json.indexOf('{');
        int end = json.lastIndexOf('}');
        if (start < 0 || end <= start) {
            return null;
        }
        try {
            Map<?, ?> parsed = JsonUtils.fromJson(json.substring(start, end + 1), Map.class);
            if (parsed == null || parsed.isEmpty()) {
                return null;
            }
            Map<String, Object> result = new LinkedHashMap<>();
            parsed.forEach((key, value) -> result.put(String.valueOf(key), value));
            return result;
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private String normalizeForMatch(String text) {
        if (text == null) {
            return "";
        }
        String cleaned = text.replace("…", "").replace("...", "")
                .toLowerCase(Locale.ROOT)
                .replaceAll("[\\s\\p{Punct}，。；：、！？（）【】《》“”‘’—–-]+", "");
        return cleaned;
    }

    private String appendReason(String current, String addition) {
        if (addition == null || addition.isBlank()) {
            return current;
        }
        if (current == null || current.isBlank()) {
            return addition;
        }
        String combined = current + "；" + addition;
        return combined.length() > 500 ? combined.substring(0, 500) : combined;
    }

    private String text(Object value) {
        if (value == null) {
            return null;
        }
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? null : text;
    }

    private String upper(String value) {
        return value == null ? null : value.toUpperCase(Locale.ROOT);
    }

    private Integer intValue(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        String text = text(value);
        if (text == null) {
            return null;
        }
        try {
            return Integer.parseInt(text);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private String safeText(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    private String truncate(String value, int maxChars) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        return trimmed.length() > maxChars ? trimmed.substring(0, maxChars) + "…" : trimmed;
    }

    private String safeMessage(Throwable throwable) {
        if (throwable == null) {
            return "未知错误";
        }
        String message = throwable.getMessage();
        return message == null || message.isBlank() ? throwable.getClass().getSimpleName() : message;
    }

    private static final class ItemDraft {
        private final String fieldKey;
        private final String fieldLabel;
        private String content;
        private String evidenceText;
        private Integer pageNumber;
        private String sourceKind;
        private String extractionStatus;
        private String reason;

        private ItemDraft(String fieldKey, String fieldLabel) {
            this.fieldKey = fieldKey;
            this.fieldLabel = fieldLabel;
        }
    }
}
