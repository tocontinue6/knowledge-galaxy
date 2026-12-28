package com.researchos.task;

import com.researchos.common.util.ClientIpContext;
import com.researchos.agent.document.DocumentArtifactService;
import com.researchos.crosspaper.CrossPaperMatchService;
import com.researchos.file.StoredFile;
import com.researchos.file.mapper.FileMapper;
import com.researchos.papergraph.PaperGraphDraftService;
import com.researchos.papergraph.mainline.PaperMainlineService;
import com.researchos.projectgraph.service.ProjectGraphBuildService;
import com.researchos.literature.extraction.BasicExtractionService;
import com.researchos.researchrelation.ResearchRelationService;
import com.researchos.reference.candidate.CandidateScreeningService;
import com.researchos.reference.candidate.ReferenceIncludeService;
import com.researchos.reference.download.CorePaperFolderService;
import com.researchos.graph.projection.GraphBackfillService;
import com.researchos.integration.zotero.service.ZoteroImportService;
import com.researchos.integration.zotero.service.ZoteroSyncService;
import com.researchos.knowledge.KnowledgeExtractionService;
import com.researchos.links.DocumentLinkService;
import com.researchos.literature.Paper;
import com.researchos.literature.analysis.LiteratureAnalysisService;
import com.researchos.literature.mapper.PaperMapper;
import com.researchos.literature.parse.DocxParsePipeline;
import com.researchos.literature.parse.PdfParsePipeline;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.researchos.notification.NotificationService;
import com.researchos.retrieval.embedding.EmbeddingService;
import com.researchos.translation.DocumentTranslationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 任务执行器：轮询 PENDING 任务并执行。
 * 单实例部署下无需分布式锁；claimNext 的条件更新已保证同一条任务不会被重复领取。
 */
@Component
public class TaskWorker {

    private static final Logger log = LoggerFactory.getLogger(TaskWorker.class);
    private static final int MAX_TASKS_PER_TICK = 3;

    private final TaskService taskService;
    private final FileMapper fileMapper;
    private final PaperMapper paperMapper;
    private final PdfParsePipeline parsePipeline;
    private final LiteratureAnalysisService analysisService;
    private final KnowledgeExtractionService knowledgeExtractionService;
    private final PaperGraphDraftService paperGraphDraftService;
    private final PaperMainlineService paperMainlineService;
    private final ProjectGraphBuildService projectGraphBuildService;
    private final EmbeddingService embeddingService;
    private final DocumentArtifactService documentArtifactService;
    private final DocumentTranslationService translationService;
    private final DocumentLinkService linkService;
    private final DocxParsePipeline docxParsePipeline;
    private final GraphBackfillService graphBackfillService;
    private final NotificationService notificationService;
    private final CrossPaperMatchService crossPaperMatchService;
    private final ZoteroImportService zoteroImportService;
    private final ZoteroSyncService zoteroSyncService;
    private final CandidateScreeningService candidateScreeningService;
    private final ReferenceIncludeService referenceIncludeService;
    private final BasicExtractionService basicExtractionService;
    private final ResearchRelationService researchRelationService;
    private final CorePaperFolderService corePaperFolderService;

    public TaskWorker(TaskService taskService, FileMapper fileMapper, PaperMapper paperMapper,
                      PdfParsePipeline parsePipeline,
                      LiteratureAnalysisService analysisService,
                      KnowledgeExtractionService knowledgeExtractionService,
                      PaperGraphDraftService paperGraphDraftService,
                      PaperMainlineService paperMainlineService,
                      ProjectGraphBuildService projectGraphBuildService,
                      EmbeddingService embeddingService,
                      DocumentArtifactService documentArtifactService,
                      DocumentTranslationService translationService,
                      DocumentLinkService linkService, DocxParsePipeline docxParsePipeline,
                      GraphBackfillService graphBackfillService,
                      NotificationService notificationService,
                      CrossPaperMatchService crossPaperMatchService,
                      ZoteroImportService zoteroImportService,
                      ZoteroSyncService zoteroSyncService,
                      CandidateScreeningService candidateScreeningService,
                      ReferenceIncludeService referenceIncludeService,
                      BasicExtractionService basicExtractionService,
                      ResearchRelationService researchRelationService,
                      CorePaperFolderService corePaperFolderService) {
        this.taskService = taskService;
        this.fileMapper = fileMapper;
        this.paperMapper = paperMapper;
        this.parsePipeline = parsePipeline;
        this.analysisService = analysisService;
        this.knowledgeExtractionService = knowledgeExtractionService;
        this.paperGraphDraftService = paperGraphDraftService;
        this.paperMainlineService = paperMainlineService;
        this.projectGraphBuildService = projectGraphBuildService;
        this.embeddingService = embeddingService;
        this.documentArtifactService = documentArtifactService;
        this.translationService = translationService;
        this.linkService = linkService;
        this.docxParsePipeline = docxParsePipeline;
        this.graphBackfillService = graphBackfillService;
        this.notificationService = notificationService;
        this.crossPaperMatchService = crossPaperMatchService;
        this.zoteroImportService = zoteroImportService;
        this.zoteroSyncService = zoteroSyncService;
        this.candidateScreeningService = candidateScreeningService;
        this.referenceIncludeService = referenceIncludeService;
        this.basicExtractionService = basicExtractionService;
        this.researchRelationService = researchRelationService;
        this.corePaperFolderService = corePaperFolderService;
    }

    @Scheduled(fixedDelayString = "${app.task.poll-interval-ms:1500}", initialDelay = 3000)
    public void poll() {
        for (int i = 0; i < MAX_TASKS_PER_TICK; i++) {
            TaskRecord task;
            try {
                task = taskService.claimNext();
            } catch (RuntimeException ex) {
                log.warn("领取任务失败：{}", ex.getMessage());
                return;
            }
            if (task == null) {
                return;
            }
            execute(task);
        }
    }

    private void execute(TaskRecord task) {
        ClientIpContext.set(task.getClientIp());
        try {
            if ("PARSE".equals(task.getTaskType())) {
                parseFile(task);
            } else if ("SUMMARY".equals(task.getTaskType())) {
                generateSummary(task);
            } else if ("KNOWLEDGE".equals(task.getTaskType())) {
                extractKnowledge(task);
            } else if ("PAPER_GRAPH".equals(task.getTaskType())) {
                buildPaperGraph(task);
            } else if ("PAPER_MAINLINE".equals(task.getTaskType())) {
                paperMainlineService.execute(task);
                taskService.markCompleted(task.getId(), 100);
                try {
                    researchRelationService.markStaleForCorePaper(task.getProjectId(), task.getBusinessId(),
                            task.getUserId(), "核心论文研究主线已更新，可能需要重新分析研究关系");
                } catch (RuntimeException ex) {
                    log.warn("标记研究关系可能过期失败 paperId={} cause={}",
                            task.getBusinessId(), ex.getMessage());
                }
                notifyPaperMainlineCompleted(task);
                log.info("研究主线生成任务完成 taskId={} projectId={} paperId={}",
                        task.getId(), task.getProjectId(), task.getBusinessId());
            } else if ("CROSS_PAPER_MATCH".equals(task.getTaskType())) {
                crossPaperMatchService.execute(task);
                taskService.markCompleted(task.getId(), 100);
                log.info("跨论文知识关联任务完成 taskId={} projectId={} crossTaskId={}",
                        task.getId(), task.getProjectId(), task.getBusinessId());
            } else if ("REFERENCE_ANALYSIS".equals(task.getTaskType())) {
                taskService.markFailed(task.getId(), "旧引用文献重要程度分析任务已停用，请使用候选 AI 精筛");
            } else if ("CANDIDATE_SCREENING".equals(task.getTaskType())) {
                candidateScreeningService.execute(task);
                taskService.markCompleted(task.getId(), 100);
                log.info("候选论文 AI 精筛任务完成 taskId={} projectId={} paperId={}",
                        task.getId(), task.getProjectId(), task.getBusinessId());
            } else if ("BASIC_EXTRACTION".equals(task.getTaskType())) {
                basicExtractionService.execute(task);
                taskService.markCompleted(task.getId(), 100);
                log.info("基础研究信息提取任务完成 taskId={} projectId={} paperId={}",
                        task.getId(), task.getProjectId(), task.getBusinessId());
            } else if ("RESEARCH_RELATION".equals(task.getTaskType())) {
                researchRelationService.execute(task);
                taskService.markCompleted(task.getId(), 100);
                log.info("研究关系分析任务完成 taskId={} projectId={} relatedPaperId={}",
                        task.getId(), task.getProjectId(), task.getBusinessId());
            } else if ("PROJECT_GRAPH_BUILD".equals(task.getTaskType())) {
                projectGraphBuildService.execute(task);
            } else if ("KNOWLEDGE_GRAPH".equals(task.getTaskType())) {
                taskService.markFailed(task.getId(), "旧知识图谱草稿链路已停用，请重新发起单篇论文图谱解析");
            } else if ("EMBEDDING".equals(task.getTaskType())) {
                generateEmbeddings(task);
            } else if ("TRANSLATE".equals(task.getTaskType())) {
                translateDocument(task);
            } else if ("COLLECT_LINKS".equals(task.getTaskType())) {
                collectLinks(task);
            } else if ("GRAPH_PROJECTION_BACKFILL".equals(task.getTaskType())) {
                graphBackfillService.execute(task);
            } else if ("ZOTERO_IMPORT".equals(task.getTaskType())) {
                zoteroImportService.execute(task);
            } else if ("ZOTERO_SYNC".equals(task.getTaskType())) {
                zoteroSyncService.execute(task);
            } else {
                taskService.markFailed(task.getId(), "未知任务类型：" + task.getTaskType());
            }
        } catch (Exception ex) {
            log.warn("任务执行异常 taskId={} cause={}", task.getId(), ex.getMessage());
            taskService.markFailed(task.getId(), ex.getMessage());
            // 只有解析任务的 businessId 是文件 ID，其他任务（摘要/知识抽取/图谱）都是文献 ID
            if ("PARSE".equals(task.getTaskType())) {
                markFileFailed(task.getBusinessId(), ex.getMessage());
                try {
                    basicExtractionService.markParseFailed(task.getProjectId(), task.getBusinessId(),
                            ex.getMessage(), task.getUserId());
                } catch (RuntimeException hookEx) {
                    log.warn("记录候选论文解析失败状态异常 fileId={} cause={}",
                            task.getBusinessId(), hookEx.getMessage());
                }
            } else if ("KNOWLEDGE".equals(task.getTaskType())) {
                updatePaperKnowledgeStatus(task.getBusinessId(), "FAILED", task.getUserId());
            }
        } finally {
            ClientIpContext.clear();
        }
    }

    /**
     * 结构化摘要：模型输出不合法时服务内部降级为 PARTIAL，任务仍算完成（前端提示部分成功）。
     */
    private void generateSummary(TaskRecord task) {
        taskService.updateProgress(task.getId(), 40);
        LiteratureAnalysisService.SummaryTaskResult result =
                analysisService.generateSummaryForTask(task.getBusinessId(), task.getUserId(),
                        task.getModelProfileId(), task.getProjectId(), task.getId());
        taskService.markCompleted(task.getId(), 100);
        documentArtifactService.onSummaryTaskCompleted(task, result);
        log.info("摘要任务完成 taskId={} paperId={} status={} summaryId={}", task.getId(),
                task.getBusinessId(), result.status(), result.summaryId());
    }

    /**
     * 候选知识抽取：写入的知识一律 PENDING，等待用户审核。
     */
    private void extractKnowledge(TaskRecord task) {
        taskService.updateProgress(task.getId(), 40);
        int created = knowledgeExtractionService.extractForTask(task.getProjectId(),
                task.getBusinessId(), task.getUserId(), task.getModelProfileId());
        taskService.markCompleted(task.getId(), 100);
        updatePaperKnowledgeStatus(task.getBusinessId(), "SUCCEEDED", task.getUserId());
        log.info("知识抽取任务完成 taskId={} paperId={} created={}", task.getId(),
                task.getBusinessId(), created);
    }

    private void updatePaperKnowledgeStatus(Long paperId, String status, Long userId) {
        if (paperId == null) {
            return;
        }
        try {
            Paper patch = new Paper();
            patch.setId(paperId);
            patch.setKnowledgeStatus(status);
            if ("SUCCEEDED".equals(status)) {
                patch.setKnowledgeExtractedAt(java.time.LocalDateTime.now());
            }
            if (userId != null) {
                patch.setUpdatedBy(userId);
            }
            paperMapper.updateById(patch);
        } catch (RuntimeException ex) {
            log.warn("更新论文知识状态失败 paperId={} status={}: {}", paperId, status, ex.getMessage());
        }
    }

    /**
     * 单篇论文图谱解析：全文理解 → 四板块提取 → 层级组装 → 语义关联 → 证据/结构校验。
     * 阶段结果写入草稿快照，失败重试从未完成阶段继续。
     */
    private void buildPaperGraph(TaskRecord task) {
        paperGraphDraftService.execute(task);
        notifyPaperGraphCompleted(task);
    }

    /**
     * 分块向量生成：失败时任务置 FAILED，检索侧仍可降级为关键词。
     */
    private void generateEmbeddings(TaskRecord task) {
        taskService.updateProgress(task.getId(), 40);
        int chunks = embeddingService.embed(task.getUserId(), task.getProjectId(), task.getBusinessId());
        taskService.markCompleted(task.getId(), 100);
        log.info("向量任务完成 taskId={} projectId={} paperId={} chunks={}", task.getId(),
                task.getProjectId(), task.getBusinessId(), chunks);
    }

    /**
     * 全文翻译：逐段翻译，失败时译文标记 FAILED，可由续译接口从断点继续。
     */
    private void translateDocument(TaskRecord task) {
        taskService.updateProgress(task.getId(), 10);
        DocumentTranslationService.TranslationTaskResult result =
                translationService.translateForTask(task);
        taskService.markCompleted(task.getId(), 100);
        documentArtifactService.onTranslationTaskCompleted(task, result);
        log.info("翻译任务完成 taskId={} translationId={} status={}", task.getId(),
                result.translationId(), result.status());
    }

    /**
     * 链接收集：仅从文献内提取，重复项由唯一键去重。
     */
    private void collectLinks(TaskRecord task) {
        taskService.updateProgress(task.getId(), 40);
        DocumentLinkService.LinkCollectResult result = linkService.collectForTask(task);
        taskService.markCompleted(task.getId(), 100);
        documentArtifactService.onLinksTaskCompleted(task, result);
        log.info("链接收集任务完成 taskId={} paperId={} created={} total={}", task.getId(),
                result.paperId(), result.created(), result.total());
    }

    /** 解析任务：按文件类型分发到 PDF / DOCX 流水线 */
    private void parseFile(TaskRecord task) {
        StoredFile file = fileMapper.selectById(task.getBusinessId());
        if (file == null || (file.getDeleted() != null && file.getDeleted() != 0L)) {
            taskService.markFailed(task.getId(), "文件不存在或已删除");
            return;
        }
        updateFileStatus(file.getId(), "PROCESSING", null, null);
        taskService.updateProgress(task.getId(), 30);

        int pages = "DOCX".equalsIgnoreCase(file.getFileType())
                ? docxParsePipeline.parse(file, task.getUserId())
                : parsePipeline.parse(file, task.getUserId());

        updateFileStatus(file.getId(), "COMPLETED", pages, null);
        taskService.markCompleted(task.getId(), 100);
        notifyParseCompleted(task.getUserId(), file, pages);

        // 解析完成后自动为该论文发起知识抽取（失败不影响解析结果）；单篇图谱改为用户按需触发
        Paper paper = paperMapper.selectOne(new LambdaQueryWrapper<Paper>()
                .eq(Paper::getFileId, file.getId())
                .eq(Paper::getDeleted, 0L)
                .orderByDesc(Paper::getId)
                .last("LIMIT 1"));
        if (paper != null) {
            // 解析完成后按标题归位核心论文 PDF，并在项目文献页同步“核心论文/关联文献”目录
            try {
                corePaperFolderService.syncPaperFolder(task.getProjectId(), paper, task.getUserId());
            } catch (RuntimeException ex) {
                log.warn("解析完成后同步核心论文目录失败 paperId={} cause={}", paper.getId(), ex.getMessage());
            }
            try {
                referenceIncludeService.onParsedFile(task.getProjectId(), paper, file.getId(), task.getUserId());
            } catch (RuntimeException ex) {
                log.warn("解析完成后处理确认纳入候选失败 paperId={} cause={}", paper.getId(), ex.getMessage());
            }
            knowledgeExtractionService.triggerAutoExtraction(task.getProjectId(), paper.getId(),
                    task.getUserId());
        }
    }

    /** 解析完成通知：通知写入失败只告警，不影响解析结果 */
    private void notifyParseCompleted(Long userId, StoredFile file, int pages) {
        if (userId == null) {
            return;
        }
        try {
            String name = file.getFileName() == null ? "文献" : "「" + file.getFileName() + "」";
            notificationService.notify(userId, NotificationService.TYPE_SYSTEM, "文献解析完成",
                    name + "已解析完成，共 " + pages + " 页，点击即可开始阅读。",
                    NotificationService.BUSINESS_FILE, file.getId());
        } catch (RuntimeException ex) {
            log.warn("解析完成通知写入失败 fileId={} cause={}", file.getId(), ex.getMessage());
        }
    }

    /** 单篇图谱生成完成通知：通知写入失败只告警，不影响图谱结果 */
    private void notifyPaperGraphCompleted(TaskRecord task) {
        notifyTaskCompleted(task, NotificationService.TYPE_PAPER_GRAPH,
                NotificationService.BUSINESS_PAPER_GRAPH, "知识图谱生成完成",
                "的知识图谱草稿已生成，请前往知识图谱查看并审核。");
    }

    /** 研究主线生成完成通知：通知写入失败只告警，不影响研究主线结果 */
    private void notifyPaperMainlineCompleted(TaskRecord task) {
        notifyTaskCompleted(task, NotificationService.TYPE_PAPER_MAINLINE,
                NotificationService.BUSINESS_PAPER_MAINLINE, "研究主线生成完成",
                "的研究主线已生成，请前往研究主线查看。");
    }

    private void notifyTaskCompleted(TaskRecord task, String notifyType, String businessType,
                                     String title, String suffix) {
        Long userId = task.getUserId() == null ? task.getCreatedBy() : task.getUserId();
        if (userId == null) {
            return;
        }
        try {
            notificationService.notify(userId, notifyType, title,
                    paperNoticeName(task.getBusinessId()) + suffix,
                    businessType, task.getBusinessId());
        } catch (RuntimeException ex) {
            log.warn("任务完成通知写入失败 taskId={} type={} cause={}",
                    task.getId(), notifyType, ex.getMessage());
        }
    }

    private String paperNoticeName(Long paperId) {
        if (paperId == null) {
            return "论文";
        }
        try {
            Paper paper = paperMapper.selectById(paperId);
            if (paper != null && paper.getTitle() != null && !paper.getTitle().isBlank()) {
                return "「" + paper.getTitle() + "」";
            }
        } catch (RuntimeException ex) {
            log.warn("读取通知论文标题失败 paperId={} cause={}", paperId, ex.getMessage());
        }
        return "论文";
    }

    private void markFileFailed(Long fileId, String message) {
        if (fileId == null) {
            return;
        }
        updateFileStatus(fileId, "FAILED", null, message);
    }

    private void updateFileStatus(Long fileId, String status, Integer pageCount, String errorMessage) {
        StoredFile patch = new StoredFile();
        patch.setId(fileId);
        patch.setProcessStatus(status);
        patch.setPageCount(pageCount);
        patch.setErrorMessage(errorMessage == null ? null : (errorMessage.length() > 480
                ? errorMessage.substring(0, 480) : errorMessage));
        fileMapper.updateById(patch);
    }
}
