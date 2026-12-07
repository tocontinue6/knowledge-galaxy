package com.researchos.audit;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 审计归档配置：保留天数与批大小，归档任务可通过开关整体关闭。
 */
@Component
@ConfigurationProperties(prefix = "app.audit")
public class AuditProperties {

    private boolean archiveEnabled = true;
    private int retentionDays = 90;
    private int batchSize = 500;

    public boolean isArchiveEnabled() {
        return archiveEnabled;
    }

    public void setArchiveEnabled(boolean archiveEnabled) {
        this.archiveEnabled = archiveEnabled;
    }

    public int getRetentionDays() {
        return retentionDays;
    }

    public void setRetentionDays(int retentionDays) {
        this.retentionDays = retentionDays;
    }

    public int getBatchSize() {
        return batchSize;
    }

    public void setBatchSize(int batchSize) {
        this.batchSize = batchSize;
    }
}
