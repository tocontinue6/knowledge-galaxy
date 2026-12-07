package com.researchos.task;

import com.researchos.file.StoredFile;
import com.researchos.file.mapper.FileMapper;
import com.researchos.knowledge.KnowledgeExtractionService;
import com.researchos.literature.analysis.LiteratureAnalysisService;
import com.researchos.literature.parse.PdfParsePipeline;
import com.researchos.retrieval.embedding.EmbeddingService;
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
    private final PdfParsePipeline parsePipeline;
    private final LiteratureAnalysisService analysisService;
    private final KnowledgeExtractionService knowledgeExtractionService;
    private final EmbeddingService embeddingService;

    public TaskWorker(TaskService taskService, FileMapper fileMapper, PdfParsePipeline parsePipeline,
                      LiteratureAnalysisService analysisService,
                      KnowledgeExtractionService knowledgeExtractionService,
                      EmbeddingService embeddingService) {
        this.taskService = taskService;
        this.fileMapper = fileMapper;
        this.parsePipeline = parsePipeline;
        this.analysisService = analysisService;
        this.knowledgeExtractionService = knowledgeExtractionService;
        this.embeddingService = embeddingService;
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
        try {
            if ("PARSE".equals(task.getTaskType())) {
                parsePdf(task);
            } else if ("SUMMARY".equals(task.getTaskType())) {
                generateSummary(task);
            } else if ("KNOWLEDGE".equals(task.getTaskType())) {
                extractKnowledge(task);
            } else if ("EMBEDDING".equals(task.getTaskType())) {
                generateEmbeddings(task);
            } else {
                taskService.markFailed(task.getId(), "未知任务类型：" + task.getTaskType());
            }
        } catch (Exception ex) {
            log.warn("任务执行异常 taskId={} cause={}", task.getId(), ex.getMessage());
            taskService.markFailed(task.getId(), ex.getMessage());
            markFileFailed(task.getBusinessId(), ex.getMessage());
        }
    }

    /**
     * 结构化摘要：模型输出不合法时服务内部降级为 PARTIAL，任务仍算完成（前端提示部分成功）。
     */
    private void generateSummary(TaskRecord task) {
        taskService.updateProgress(task.getId(), 40);
        String status = analysisService.generateSummaryForTask(task.getBusinessId(), task.getUserId());
        taskService.markCompleted(task.getId(), 100);
        log.info("摘要任务完成 taskId={} paperId={} status={}", task.getId(), task.getBusinessId(), status);
    }

    /**
     * 候选知识抽取：写入的知识一律 PENDING，等待用户审核。
     */
    private void extractKnowledge(TaskRecord task) {
        taskService.updateProgress(task.getId(), 40);
        int created = knowledgeExtractionService.extractForTask(task.getProjectId(),
                task.getBusinessId(), task.getUserId());
        taskService.markCompleted(task.getId(), 100);
        log.info("知识抽取任务完成 taskId={} paperId={} created={}", task.getId(),
                task.getBusinessId(), created);
    }

    /**
     * 分块向量生成：失败时任务置 FAILED，检索侧仍可降级为关键词。
     */
    private void generateEmbeddings(TaskRecord task) {
        taskService.updateProgress(task.getId(), 40);
        int chunks = embeddingService.embed(task.getProjectId(), task.getBusinessId());
        taskService.markCompleted(task.getId(), 100);
        log.info("向量任务完成 taskId={} projectId={} paperId={} chunks={}", task.getId(),
                task.getProjectId(), task.getBusinessId(), chunks);
    }

    private void parsePdf(TaskRecord task) {        StoredFile file = fileMapper.selectById(task.getBusinessId());
        if (file == null || (file.getDeleted() != null && file.getDeleted() != 0L)) {
            taskService.markFailed(task.getId(), "文件不存在或已删除");
            return;
        }
        updateFileStatus(file.getId(), "PROCESSING", null, null);
        taskService.updateProgress(task.getId(), 30);

        int pages = parsePipeline.parse(file, task.getUserId());

        updateFileStatus(file.getId(), "COMPLETED", pages, null);
        taskService.markCompleted(task.getId(), 100);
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
