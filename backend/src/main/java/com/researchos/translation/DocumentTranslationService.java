package com.researchos.translation;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.researchos.agent.AgentRun;
import com.researchos.agent.AgentRunService;
import com.researchos.agent.dto.RunContext;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.PageResult;
import com.researchos.common.result.ResultCode;
import com.researchos.common.util.JsonUtils;
import com.researchos.glossary.GlossaryService;
import com.researchos.literature.Paper;
import com.researchos.literature.PaperChunk;
import com.researchos.literature.PaperService;
import com.researchos.literature.ProjectPaper;
import com.researchos.literature.mapper.PaperChunkMapper;
import com.researchos.literature.mapper.PaperMapper;
import com.researchos.literature.mapper.ProjectPaperMapper;
import com.researchos.memory.dto.MemoryInjection;
import com.researchos.memory.service.MemoryContextService;
import com.researchos.model.EffectiveModelResolver;
import com.researchos.model.ModelClient;
import com.researchos.observability.ModelCallContext;
import com.researchos.model.ModelProfile;
import com.researchos.model.ModelProfileService;
import com.researchos.model.PromptTemplates;
import com.researchos.project.ProjectAccessGuard;
import com.researchos.task.TaskRecord;
import com.researchos.task.TaskService;
import com.researchos.translation.dto.TranslationResponse;
import com.researchos.translation.dto.TranslationSegmentResponse;
import com.researchos.translation.dto.TranslationStartResult;
import com.researchos.translation.mapper.DocumentTranslationMapper;
import com.researchos.translation.mapper.DocumentTranslationSegmentMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 全文翻译用例：按文献分块建立双语段落，后台任务逐段翻译。
 * 同文献 + 目标语言只保留一份生效译文；模型或术语表版本变化时软删旧译文并重新生成；
 * 中断后从未完成段落继续，已完成段落不重复调用模型。
 */
@Service
public class DocumentTranslationService {

    private static final Logger log = LoggerFactory.getLogger(DocumentTranslationService.class);
    private static final Pattern LANG_PATTERN = Pattern.compile("[A-Za-z]{2,8}(-[A-Za-z0-9]{2,8})?");
    private static final Set<String> ACTIVE_STATUS = Set.of("PENDING", "RUNNING", "PAUSED", "FAILED");
    private static final int MAX_PAGE_SIZE = 200;
    private static final String AGENT_TYPE = "DOCUMENT_TRANSLATE";
    private static final int MAX_SEGMENT_CHARS = 4000;
    private static final int MAX_SEGMENTS = 400;

    private final ProjectAccessGuard accessGuard;
    private final ProjectPaperMapper projectPaperMapper;
    private final PaperService paperService;
    private final PaperMapper paperMapper;
    private final PaperChunkMapper paperChunkMapper;
    private final DocumentTranslationMapper translationMapper;
    private final DocumentTranslationSegmentMapper segmentMapper;
    private final TaskService taskService;
    private final AgentRunService agentRunService;
    private final GlossaryService glossaryService;
    private final ModelProfileService modelProfileService;
    private final EffectiveModelResolver modelResolver;
    private final PromptTemplates promptTemplates;
    private final MemoryContextService memoryContextService;

    public DocumentTranslationService(ProjectAccessGuard accessGuard,
                                      ProjectPaperMapper projectPaperMapper, PaperService paperService,
                                      PaperMapper paperMapper, PaperChunkMapper paperChunkMapper,
                                      DocumentTranslationMapper translationMapper,
                                      DocumentTranslationSegmentMapper segmentMapper,
                                      TaskService taskService, AgentRunService agentRunService,
                                      GlossaryService glossaryService,
                                      ModelProfileService modelProfileService,
                                      EffectiveModelResolver modelResolver,
                                      PromptTemplates promptTemplates,
                                      MemoryContextService memoryContextService) {
        this.accessGuard = accessGuard;
        this.projectPaperMapper = projectPaperMapper;
        this.paperService = paperService;
        this.paperMapper = paperMapper;
        this.paperChunkMapper = paperChunkMapper;
        this.translationMapper = translationMapper;
        this.segmentMapper = segmentMapper;
        this.taskService = taskService;
        this.agentRunService = agentRunService;
        this.glossaryService = glossaryService;
        this.modelProfileService = modelProfileService;
        this.modelResolver = modelResolver;
        this.promptTemplates = promptTemplates;
        this.memoryContextService = memoryContextService;
    }

    /**
     * 发起全文翻译：命中同模型同术语表版本的已完成译文时直接返回缓存；
     * 模型或术语表变化时软删旧译文并重新生成；未完成任务按断点续译处理。
     */
    @Transactional
    public TranslationStartResult start(Long projectId, Long paperId, String targetLang,
                                        Long modelProfileId, Long userId, String roleCode) {
        accessGuard.require(projectId, userId, roleCode);
        requirePaperInProject(projectId, paperId);
        Paper paper = requireParsedPaper(paperId);
        String lang = normalizeLang(targetLang);
        ModelProfile profile = modelProfileService.requireUsable(userId, modelProfileId);
        int glossaryVersion = glossaryService.versionOf(projectId);

        DocumentTranslation existing = findActive(paperId, lang);
        if (existing != null
                && "COMPLETED".equals(existing.getStatus())
                && sameSignature(existing, modelProfileId, glossaryVersion)) {
            return new TranslationStartResult(existing.getId(), null, null, true, "COMPLETED");
        }
        if (existing != null && ACTIVE_STATUS.contains(existing.getStatus())
                && sameSignature(existing, modelProfileId, glossaryVersion)) {
            return queue(existing, projectId, userId, roleCode);
        }
        if (existing != null) {
            // 换模型或术语表已变更：软删旧译文，重新生成，旧产物仍可追溯
            translationMapper.update(null, new LambdaUpdateWrapper<DocumentTranslation>()
                    .eq(DocumentTranslation::getId, existing.getId())
                    .setSql("deleted = id"));
        }

        DocumentTranslation translation = createTranslation(paper, lang, modelProfileId,
                glossaryVersion);
        buildSegments(translation);
        return queue(translation, projectId, userId, roleCode);
    }

    /** 断点续译：把失败或暂停的译文重新入队，已完成段落不会重复翻译 */
    @Transactional
    public TranslationStartResult resume(Long paperId, Long translationId, Long userId,
                                         String roleCode) {
        paperService.requireAccessible(paperId, userId, roleCode);
        DocumentTranslation translation = requireTranslation(paperId, translationId);
        if ("COMPLETED".equals(translation.getStatus())) {
            throw new BusinessException(ResultCode.STATE_CONFLICT, "该译文已完成，无需续译");
        }
        Long projectId = firstProjectOf(translation.getPaperId());
        translationMapper.update(null, new LambdaUpdateWrapper<DocumentTranslation>()
                .eq(DocumentTranslation::getId, translationId)
                .set(DocumentTranslation::getStatus, "PENDING")
                .set(DocumentTranslation::getErrorMessage, null));
        translation.setStatus("PENDING");
        translation.setErrorMessage(null);
        return queue(translation, projectId, userId, roleCode);
    }

    public List<TranslationResponse> list(Long paperId, Long userId, String roleCode) {
        paperService.requireAccessible(paperId, userId, roleCode);
        return translationMapper.selectList(new LambdaQueryWrapper<DocumentTranslation>()
                        .eq(DocumentTranslation::getPaperId, paperId)
                        .eq(DocumentTranslation::getDeleted, 0L)
                        .orderByDesc(DocumentTranslation::getId))
                .stream().map(this::toResponse).toList();
    }

    public PageResult<TranslationSegmentResponse> segments(Long paperId, Long translationId,
                                                           int pageNum, int pageSize, Long userId,
                                                           String roleCode) {
        paperService.requireAccessible(paperId, userId, roleCode);
        requireTranslation(paperId, translationId);
        int safePageNum = Math.max(pageNum, 1);
        int safePageSize = Math.min(Math.max(pageSize, 1), MAX_PAGE_SIZE);
        Page<DocumentTranslationSegment> page = segmentMapper.selectPage(new Page<>(safePageNum,
                        safePageSize), new LambdaQueryWrapper<DocumentTranslationSegment>()
                .eq(DocumentTranslationSegment::getTranslationId, translationId)
                .eq(DocumentTranslationSegment::getDeleted, 0L)
                .orderByAsc(DocumentTranslationSegment::getSegmentIndex));
        List<TranslationSegmentResponse> records = page.getRecords().stream()
                .map(this::toSegmentResponse).toList();
        return new PageResult<>(records, page.getTotal(), safePageNum, safePageSize);
    }

    /**
     * 任务执行入口：逐段翻译未完成段落，每完成一段回写进度，结束后标记译文完成。
     * 模型异常时把译文标记为 FAILED 并抛出，任务中心可重试续译。
     */
    public TranslationTaskResult translateForTask(TaskRecord task) {
        DocumentTranslation translation = translationMapper.selectById(task.getBusinessId());
        if (translation == null || (translation.getDeleted() != null && translation.getDeleted() != 0L)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "译文不存在或已删除");
        }
        if ("COMPLETED".equals(translation.getStatus())) {
            return new TranslationTaskResult("COMPLETED", translation.getId());
        }
        Long projectId = task.getProjectId() != null ? task.getProjectId()
                : firstProjectOf(translation.getPaperId());
        // 翻译只注入表达偏好（ANSWER_PREFERENCE），整份译文只装配一次，运行记录只保存使用的记忆 ID
        MemoryInjection memory = memoryContextService.assemble(task.getUserId(), projectId, "TRANSLATE");
        if (!memory.memoryIds().isEmpty()) {
            AgentRun run = agentRunService.findByTaskId(task.getId());
            if (run != null) {
                agentRunService.saveMemoryIds(run.getId(), memory.memoryIds());
            }
        }
        String memoryBlock = memory.block();
        translationMapper.update(null, new LambdaUpdateWrapper<DocumentTranslation>()
                .eq(DocumentTranslation::getId, translation.getId())
                .set(DocumentTranslation::getStatus, "RUNNING")
                .set(DocumentTranslation::getErrorMessage, null));
        try {
            ModelCallContext.open(task.getUserId(), null, task.getId(), "TRANSLATE");
            ModelClient client = resolveClient(translation.getModelProfileId(), task.getUserId());
            List<DocumentTranslationSegment> pending = segmentMapper.selectList(
                    new LambdaQueryWrapper<DocumentTranslationSegment>()
                            .eq(DocumentTranslationSegment::getTranslationId, translation.getId())
                            .eq(DocumentTranslationSegment::getDeleted, 0L)
                            .and(wrapper -> wrapper.isNull(DocumentTranslationSegment::getTargetText)
                                    .or().ne(DocumentTranslationSegment::getStatus, "COMPLETED"))
                            .orderByAsc(DocumentTranslationSegment::getSegmentIndex));
            int total = translation.getSegmentCount() == null ? 0 : translation.getSegmentCount();
            int done = translation.getTranslatedCount() == null ? 0 : translation.getTranslatedCount();
            for (DocumentTranslationSegment segment : pending) {
                String constraints = glossaryService.translationConstraints(projectId,
                        segment.getSourceText());
                String userPrompt = buildPrompt(translation.getTargetLang(), constraints,
                        segment.getSourceText(), memoryBlock);
                String target = client.complete(promptTemplates.translate(), userPrompt);
                if (target == null || target.isBlank()) {
                    throw new BusinessException(ResultCode.MODEL_CALL_FAILED, "模型未返回译文");
                }
                DocumentTranslationSegment patch = new DocumentTranslationSegment();
                patch.setId(segment.getId());
                patch.setTargetText(target.trim());
                patch.setStatus("COMPLETED");
                patch.setTokenCount((int) Math.ceil(segment.getSourceText().length() / 1.6));
                segmentMapper.updateById(patch);
                done++;
                translationMapper.update(null, new LambdaUpdateWrapper<DocumentTranslation>()
                        .eq(DocumentTranslation::getId, translation.getId())
                        .set(DocumentTranslation::getTranslatedCount, done));
                updateTaskProgress(task.getId(), done, total);
            }
            translationMapper.update(null, new LambdaUpdateWrapper<DocumentTranslation>()
                    .eq(DocumentTranslation::getId, translation.getId())
                    .set(DocumentTranslation::getStatus, "COMPLETED")
                    .set(DocumentTranslation::getTranslatedCount, done)
                    .set(DocumentTranslation::getErrorMessage, null));
            return new TranslationTaskResult("COMPLETED", translation.getId());
        } catch (RuntimeException ex) {
            markFailed(translation.getId(), ex.getMessage());
            throw ex;
        } finally {
            ModelCallContext.clear();
        }
    }

    private void updateTaskProgress(Long taskId, int done, int total) {
        int progress = total <= 0 ? 50 : Math.min(90, 10 + (int) (80.0 * done / total));
        taskService.updateProgress(taskId, progress);
    }

    private void markFailed(Long translationId, String message) {
        translationMapper.update(null, new LambdaUpdateWrapper<DocumentTranslation>()
                .eq(DocumentTranslation::getId, translationId)
                .set(DocumentTranslation::getStatus, "FAILED")
                .set(DocumentTranslation::getErrorMessage, truncate(message)));
    }

    private TranslationStartResult queue(DocumentTranslation translation, Long projectId,
                                         Long userId, String roleCode) {
        TaskRecord task = taskService.createTranslateTask(userId, projectId, translation.getId());
        AgentRun run = agentRunService.createRun(projectId, null, userId, AGENT_TYPE,
                translation.getModelProfileId(), "全文翻译：" + translation.getTargetLang());
        agentRunService.bindTask(run.getId(), task.getId());
        RunContext context = new RunContext(null, translation.getPaperId(), null, null, null,
                task.getId(), null, translation.getGlossaryVersion(), null, null, null, null,
                null, null, null, null, null);
        agentRunService.saveContext(run.getId(), JsonUtils.toJson(context));
        agentRunService.markRunning(run.getId(), "TASK_QUEUED");
        return new TranslationStartResult(translation.getId(), run.getId(), task.getId(), false,
                task.getStatus());
    }

    private DocumentTranslation createTranslation(Paper paper, String lang, Long modelProfileId,
                                                  int glossaryVersion) {
        DocumentTranslation translation = new DocumentTranslation();
        translation.setPaperId(paper.getId());
        translation.setSourceLang(paper.getLanguage());
        translation.setTargetLang(lang);
        translation.setModelProfileId(modelProfileId);
        translation.setGlossaryVersion(glossaryVersion);
        translation.setStatus("PENDING");
        translation.setSegmentCount(0);
        translation.setTranslatedCount(0);
        translation.setVersion(0);
        translation.setDeleted(0L);
        translationMapper.insert(translation);
        return translation;
    }

    /**
     * 以文献分块为翻译段落：分块自带物理页与顺序，天然支持分页读取与断点续译。
     */
    private void buildSegments(DocumentTranslation translation) {
        List<PaperChunk> chunks = paperChunkMapper.selectList(
                new LambdaQueryWrapper<PaperChunk>()
                        .eq(PaperChunk::getPaperId, translation.getPaperId())
                        .eq(PaperChunk::getDeleted, 0L)
                        .orderByAsc(PaperChunk::getChunkIndex)
                        .last("LIMIT " + MAX_SEGMENTS));
        int index = 1;
        for (PaperChunk chunk : chunks) {
            String source = chunk.getChunkText() == null ? "" : chunk.getChunkText().trim();
            if (source.isEmpty()) {
                continue;
            }
            DocumentTranslationSegment segment = new DocumentTranslationSegment();
            segment.setTranslationId(translation.getId());
            segment.setSegmentIndex(index);
            segment.setPageNumber(chunk.getPageNumber());
            segment.setParagraphIndex(chunk.getChunkIndex());
            segment.setSourceText(source.length() > MAX_SEGMENT_CHARS
                    ? source.substring(0, MAX_SEGMENT_CHARS) : source);
            segment.setStatus("PENDING");
            segment.setTokenCount(0);
            segment.setDeleted(0L);
            segmentMapper.insert(segment);
            index++;
        }
        translationMapper.update(null, new LambdaUpdateWrapper<DocumentTranslation>()
                .eq(DocumentTranslation::getId, translation.getId())
                .set(DocumentTranslation::getSegmentCount, index - 1));
    }

    /** 翻译同样经过统一解析：演示模式下强制离线，避免绕过用户偏好。 */
    private ModelClient resolveClient(Long modelProfileId, Long userId) {
        return modelResolver.resolveSnapshot(userId, modelProfileId).client();
    }

    private String buildPrompt(String targetLang, String constraints, String source,
                               String memoryBlock) {
        StringBuilder prompt = new StringBuilder("目标语言：").append(targetLang).append('\n');
        if (constraints != null && !constraints.isBlank()) {
            prompt.append("术语表约束（必须遵守）：\n").append(constraints).append('\n');
        }
        if (memoryBlock != null && !memoryBlock.isBlank()) {
            prompt.append(memoryBlock).append('\n');
        }
        prompt.append("原文：\n").append(source);
        return prompt.toString();
    }

    private String normalizeLang(String targetLang) {
        String lang = targetLang == null ? "" : targetLang.trim();
        if (lang.isEmpty()) {
            throw new BusinessException(ResultCode.PARAM_VALIDATION_FAILED, "请选择目标语言");
        }
        if (!LANG_PATTERN.matcher(lang).matches()) {
            throw new BusinessException(ResultCode.PARAM_VALIDATION_FAILED,
                    "目标语言格式不合法，例如 zh-CN / en-US");
        }
        return lang;
    }

    private Paper requireParsedPaper(Long paperId) {
        Paper paper = paperMapper.selectById(paperId);
        if (paper == null || (paper.getDeleted() != null && paper.getDeleted() != 0L)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "文献不存在或已删除");
        }
        if (!"COMPLETED".equals(paper.getParseStatus())) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                    "文献尚未解析完成，暂不能翻译");
        }
        return paper;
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

    private Long firstProjectOf(Long paperId) {
        List<ProjectPaper> links = projectPaperMapper.selectList(new LambdaQueryWrapper<ProjectPaper>()
                .eq(ProjectPaper::getPaperId, paperId)
                .eq(ProjectPaper::getDeleted, 0L)
                .orderByAsc(ProjectPaper::getId)
                .last("LIMIT 1"));
        return links.isEmpty() ? null : links.get(0).getProjectId();
    }

    private DocumentTranslation findActive(Long paperId, String targetLang) {
        List<DocumentTranslation> rows = translationMapper.selectList(
                new LambdaQueryWrapper<DocumentTranslation>()
                        .eq(DocumentTranslation::getPaperId, paperId)
                        .eq(DocumentTranslation::getTargetLang, targetLang)
                        .eq(DocumentTranslation::getDeleted, 0L)
                        .orderByDesc(DocumentTranslation::getId)
                        .last("LIMIT 1"));
        return rows.isEmpty() ? null : rows.get(0);
    }

    private DocumentTranslation requireTranslation(Long paperId, Long translationId) {
        DocumentTranslation row = translationMapper.selectById(translationId);
        if (row == null || (row.getDeleted() != null && row.getDeleted() != 0L)
                || !paperId.equals(row.getPaperId())) {
            throw new BusinessException(ResultCode.NOT_FOUND, "译文不存在或已删除");
        }
        return row;
    }

    private boolean sameSignature(DocumentTranslation translation, Long modelProfileId,
                                  int glossaryVersion) {
        int storedVersion = translation.getGlossaryVersion() == null ? 0
                : translation.getGlossaryVersion();
        return Objects.equals(translation.getModelProfileId(), modelProfileId)
                && storedVersion == glossaryVersion;
    }

    private TranslationResponse toResponse(DocumentTranslation row) {
        return new TranslationResponse(row.getId(), row.getPaperId(), row.getSourceLang(),
                row.getTargetLang(), row.getModelProfileId(), row.getStatus(),
                row.getSegmentCount(), row.getTranslatedCount(), row.getErrorMessage(),
                row.getCreatedAt(), row.getUpdatedAt());
    }

    private TranslationSegmentResponse toSegmentResponse(DocumentTranslationSegment row) {
        return new TranslationSegmentResponse(row.getId(), row.getSegmentIndex(), row.getPageNumber(),
                row.getParagraphIndex(), row.getSourceText(), row.getTargetText(), row.getStatus());
    }

    private String truncate(String message) {
        if (message == null) {
            return null;
        }
        return message.length() > 480 ? message.substring(0, 480) : message;
    }

    /** 翻译任务结果：状态用于任务日志，译文编号用于运行产物回写 */
    public record TranslationTaskResult(String status, Long translationId) {
    }
}
