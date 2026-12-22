package com.researchos.reference.download.batch;

import com.researchos.reference.download.ReferenceDownloadProperties;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * 引用论文批量下载后台 Worker（阶段 7，第一版不引入消息队列）。
 * 使用独立单线程定时轮询 MySQL 任务表：页面关闭后继续执行，服务重启后先恢复中断任务再继续。
 */
@Component
public class ReferenceDownloadWorker {

    private static final Logger log = LoggerFactory.getLogger(ReferenceDownloadWorker.class);

    private final ReferenceDownloadBatchService batchService;
    private final ReferenceDownloadProperties properties;
    private ScheduledExecutorService executor;

    public ReferenceDownloadWorker(ReferenceDownloadBatchService batchService,
                                   ReferenceDownloadProperties properties) {
        this.batchService = batchService;
        this.properties = properties;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void start() {
        try {
            batchService.recoverInterruptedTasks();
        } catch (RuntimeException ex) {
            log.warn("恢复引用论文批量下载任务失败：{}", ex.getMessage());
        }
        long intervalMs = Math.max(500L, properties.getPollIntervalMs());
        executor = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "reference-download-worker");
            thread.setDaemon(true);
            return thread;
        });
        executor.scheduleWithFixedDelay(this::tick, intervalMs, intervalMs, TimeUnit.MILLISECONDS);
        log.info("引用论文批量下载 Worker 已启动，轮询间隔 {}ms", intervalMs);
    }

    private void tick() {
        try {
            ReferenceDownloadTask task = batchService.claimNextTask();
            if (task != null) {
                batchService.executeTask(task);
            }
        } catch (RuntimeException ex) {
            log.warn("引用论文批量下载 Worker 轮询异常：{}", ex.getMessage());
        }
    }

    @PreDestroy
    public void stop() {
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
    }
}
