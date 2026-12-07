package com.researchos.audit;

import com.researchos.audit.mapper.OperationLogArchiveMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/**
 * 审计日志归档：把超过保留期的主表记录分批搬到归档表后从主表删除。
 * 整个归档在一个事务内分批执行（批大小可控），每天一次，避免主表长期膨胀。
 */
@Service
public class AuditArchiveService {

    /** 单次归档最多搬运的批数，防止异常数据导致无限循环 */
    private static final int MAX_BATCHES = 200;

    private final OperationLogArchiveMapper archiveMapper;
    private final AuditProperties properties;

    public AuditArchiveService(OperationLogArchiveMapper archiveMapper,
                               AuditProperties properties) {
        this.archiveMapper = archiveMapper;
        this.properties = properties;
    }

    @Transactional(rollbackFor = Exception.class)
    public int archiveExpired() {
        int retentionDays = Math.max(properties.getRetentionDays(), 1);
        LocalDateTime cutoff = LocalDateTime.now().minusDays(retentionDays);
        int batchSize = Math.min(Math.max(properties.getBatchSize(), 100), 2000);
        int total = 0;
        for (int batch = 0; batch < MAX_BATCHES; batch++) {
            int copied = archiveMapper.copyBatch(cutoff, batchSize);
            if (copied == 0) {
                break;
            }
            archiveMapper.deleteBatch(cutoff, batchSize);
            total += copied;
        }
        return total;
    }
}
