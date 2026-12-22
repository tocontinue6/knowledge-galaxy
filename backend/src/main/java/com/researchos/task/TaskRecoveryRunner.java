package com.researchos.task;

import com.researchos.crosspaper.CrossPaperTask;
import com.researchos.crosspaper.mapper.CrossPaperTaskMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 服务重启后恢复遗留的 RUNNING 任务：
 * 单实例部署下，启动时仍为 RUNNING 的任务一定是上一个进程中断遗留。
 * - 已完成的跨论文匹配（业务任务已 SUCCESS）直接补记为 COMPLETED，避免重复覆盖统计；
 * - 其余任务重新排队，由 Worker 继续执行（PAPER_GRAPH 会复用已有草稿从已完成阶段续跑）。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class TaskRecoveryRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(TaskRecoveryRunner.class);
    private final TaskService taskService;
    private final CrossPaperTaskMapper crossPaperTaskMapper;

    public TaskRecoveryRunner(TaskService taskService, CrossPaperTaskMapper crossPaperTaskMapper) {
        this.taskService = taskService;
        this.crossPaperTaskMapper = crossPaperTaskMapper;
    }

    @Override
    public void run(ApplicationArguments args) {
        List<TaskRecord> running;
        try {
            running = taskService.listRunningTasks();
        } catch (RuntimeException ex) {
            log.warn("检查遗留 RUNNING 任务失败：{}", ex.getMessage());
            return;
        }
        if (running == null || running.isEmpty()) {
            return;
        }
        for (TaskRecord task : running) {
            try {
                if (CrossPaperMatchServiceNames.CROSS_PAPER_MATCH.equals(task.getTaskType())) {
                    CrossPaperTask crossTask = task.getBusinessId() == null
                            ? null : crossPaperTaskMapper.selectById(task.getBusinessId());
                    if (crossTask != null && "SUCCESS".equals(crossTask.getStatus())) {
                        taskService.markCompleted(task.getId(), 100);
                        log.info("服务重启恢复：跨论文匹配业务已完成，补记任务完成 taskId={} crossTaskId={}",
                                task.getId(), task.getBusinessId());
                        continue;
                    }
                    if (crossTask != null && "FAILED".equals(crossTask.getStatus())) {
                        taskService.markFailed(task.getId(), crossTask.getErrorMessage());
                        log.info("服务重启恢复：跨论文匹配业务已失败，补记任务失败 taskId={} crossTaskId={}",
                                task.getId(), task.getBusinessId());
                        continue;
                    }
                }
                taskService.requeueInterruptedTask(task.getId());
                log.warn("服务重启恢复：未完成任务重新排队 taskId={} type={} businessId={}",
                        task.getId(), task.getTaskType(), task.getBusinessId());
            } catch (RuntimeException ex) {
                log.warn("服务重启恢复任务失败 taskId={} cause={}", task.getId(), ex.getMessage());
            }
        }
    }

    /** 避免直接依赖跨论文任务类型常量带来的循环依赖，这里保留本地常量。 */
    private static final class CrossPaperMatchServiceNames {
        private static final String CROSS_PAPER_MATCH = "CROSS_PAPER_MATCH";
    }
}
