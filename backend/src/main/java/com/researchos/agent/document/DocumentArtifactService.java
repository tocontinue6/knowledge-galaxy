package com.researchos.agent.document;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.researchos.agent.AgentEventPublisher;
import com.researchos.agent.AgentRun;
import com.researchos.agent.AgentRunService;
import com.researchos.agent.dto.RunContext;
import com.researchos.agent.mapper.AgentRunMapper;
import com.researchos.common.util.JsonUtils;
import com.researchos.links.DocumentLinkService;
import com.researchos.literature.Paper;
import com.researchos.literature.PaperSummary;
import com.researchos.literature.analysis.LiteratureAnalysisService;
import com.researchos.literature.mapper.PaperMapper;
import com.researchos.literature.mapper.PaperSummaryMapper;
import com.researchos.notification.NotificationService;
import com.researchos.task.TaskRecord;
import com.researchos.translation.DocumentTranslationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/**
 * 文档动作产物回写：后台任务完成后，把产物编号与状态写回关联的 Agent 运行，
 * 补记摘要生成时的术语表版本，并给发起人发送站内通知。
 */
@Service
public class DocumentArtifactService {

    private static final Logger log = LoggerFactory.getLogger(DocumentArtifactService.class);
    private static final String BUSINESS_PAPER_SUMMARY = "PAPER_SUMMARY";
    private static final String BUSINESS_PAPER_TRANSLATION = "PAPER_TRANSLATION";
    private static final String BUSINESS_PAPER_LINKS = "PAPER_LINKS";

    private final AgentRunMapper runMapper;
    private final AgentRunService agentRunService;
    private final AgentEventPublisher eventPublisher;
    private final PaperSummaryMapper paperSummaryMapper;
    private final PaperMapper paperMapper;
    private final NotificationService notificationService;

    public DocumentArtifactService(AgentRunMapper runMapper, AgentRunService agentRunService,
                                   AgentEventPublisher eventPublisher,
                                   PaperSummaryMapper paperSummaryMapper, PaperMapper paperMapper,
                                   NotificationService notificationService) {
        this.runMapper = runMapper;
        this.agentRunService = agentRunService;
        this.eventPublisher = eventPublisher;
        this.paperSummaryMapper = paperSummaryMapper;
        this.paperMapper = paperMapper;
        this.notificationService = notificationService;
    }

    /**
     * 摘要任务完成回调：同一任务可能被多次发起，按 task_id 统一回写所有进行中的运行。
     * 回写失败只告警，不影响任务本身的结果。
     */
    public void onSummaryTaskCompleted(TaskRecord task,
                                       LiteratureAnalysisService.SummaryTaskResult result) {
        try {
            List<AgentRun> runs = runningRuns(task.getId());
            for (AgentRun run : runs) {
                RunContext base = contextOf(run);
                if (result.summaryId() != null && base.glossaryVersion() != null) {
                    PaperSummary patch = new PaperSummary();
                    patch.setId(result.summaryId());
                    patch.setGlossaryVersion(base.glossaryVersion());
                    paperSummaryMapper.updateById(patch);
                }
                completeRun(run, base.withArtifact("SUMMARY", result.summaryId(), result.status()));
            }
            Paper paper = paperMapper.selectById(task.getBusinessId());
            String statusText = "PARTIAL".equals(result.status())
                    ? "已生成部分结构化结果" : "已完成结构化总结";
            notifyUser(task, "文献总结已完成", paperTitle(paper) + statusText + "，可在文献详情中查看。",
                    BUSINESS_PAPER_SUMMARY);
        } catch (RuntimeException ex) {
            log.warn("摘要产物回写失败 taskId={} cause={}", task.getId(), ex.getMessage());
        }
    }

    /** 全文翻译任务完成回调：回写译文编号并通知 */
    public void onTranslationTaskCompleted(TaskRecord task,
                                           DocumentTranslationService.TranslationTaskResult result) {
        try {
            for (AgentRun run : runningRuns(task.getId())) {
                RunContext base = contextOf(run);
                completeRun(run, base.withArtifact("TRANSLATION", result.translationId(),
                        result.status()));
            }
            Paper paper = paperMapper.selectById(task.getBusinessId());
            notifyUser(task, "全文翻译已完成", paperTitle(paper) + "的双语对照已生成，可在阅读器中查看。",
                    BUSINESS_PAPER_TRANSLATION);
        } catch (RuntimeException ex) {
            log.warn("翻译产物回写失败 taskId={} cause={}", task.getId(), ex.getMessage());
        }
    }

    /** 链接收集任务完成回调：回写文献编号并通知新增数量 */
    public void onLinksTaskCompleted(TaskRecord task, DocumentLinkService.LinkCollectResult result) {
        try {
            for (AgentRun run : runningRuns(task.getId())) {
                RunContext base = contextOf(run);
                completeRun(run, base.withArtifact("LINKS", result.paperId(), "COMPLETED"));
            }
            Paper paper = paperMapper.selectById(task.getBusinessId());
            notifyUser(task, "链接收集已完成",
                    paperTitle(paper) + "共归档 " + result.total() + " 条链接（本次新增 "
                            + result.created() + " 条）。", BUSINESS_PAPER_LINKS);
        } catch (RuntimeException ex) {
            log.warn("链接产物回写失败 taskId={} cause={}", task.getId(), ex.getMessage());
        }
    }

    private List<AgentRun> runningRuns(Long taskId) {
        return runMapper.selectList(new LambdaQueryWrapper<AgentRun>()
                .eq(AgentRun::getTaskId, taskId)
                .eq(AgentRun::getStatus, "RUNNING")
                .eq(AgentRun::getDeleted, 0L));
    }

    private RunContext contextOf(AgentRun run) {
        RunContext context = agentRunService.parseContext(run.getContextJson());
        return context == null ? RunContext.EMPTY : context;
    }

    private void completeRun(AgentRun run, RunContext context) {
        agentRunService.saveContext(run.getId(), JsonUtils.toJson(context));
        agentRunService.markCompleted(run.getId());
        eventPublisher.publish(run.getId(), "run_completed",
                Map.of("messageId", "", "usage", Map.of()));
        eventPublisher.finish(run.getId());
    }

    private void notifyUser(TaskRecord task, String title, String content, String businessType) {
        notificationService.notify(task.getUserId(), NotificationService.TYPE_SYSTEM, title, content,
                businessType, task.getBusinessId());
    }

    private String paperTitle(Paper paper) {
        return paper == null || paper.getTitle() == null ? "文献" : "《" + paper.getTitle() + "》";
    }
}
