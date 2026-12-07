package com.researchos.audit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 审计归档定时任务：每天 03:30 把超过保留期的日志搬入归档表。
 * 结束后日志输出搬运行数；异常只告警，不影响在线业务。
 */
@Component
public class AuditArchiveJob {

    private static final Logger log = LoggerFactory.getLogger(AuditArchiveJob.class);

    private final AuditArchiveService archiveService;
    private final AuditProperties properties;

    public AuditArchiveJob(AuditArchiveService archiveService, AuditProperties properties) {
        this.archiveService = archiveService;
        this.properties = properties;
    }

    @Scheduled(cron = "${app.audit.archive-cron:0 30 3 * * ?}")
    public int run() {
        if (!properties.isArchiveEnabled()) {
            return 0;
        }
        try {
            int moved = archiveService.archiveExpired();
            log.info("审计日志归档完成 moved={} retentionDays={}", moved, properties.getRetentionDays());
            return moved;
        } catch (RuntimeException ex) {
            log.warn("审计日志归档失败 cause={}", ex.getMessage());
            return 0;
        }
    }
}
