package com.researchos.audit;

import com.researchos.audit.mapper.OperationLogArchiveMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 审计归档单元测试：按保留期计算截止时间、分批搬运直到没有数据、空表不执行删除。
 */
@ExtendWith(MockitoExtension.class)
class AuditArchiveServiceTest {

    @Mock
    private OperationLogArchiveMapper archiveMapper;

    private AuditProperties properties;
    private AuditArchiveService service;

    @BeforeEach
    void setUp() {
        properties = new AuditProperties();
        properties.setRetentionDays(90);
        properties.setBatchSize(500);
        service = new AuditArchiveService(archiveMapper, properties);
    }

    @Test
    void archiveShouldCopyAndDeleteInBatches() {
        when(archiveMapper.copyBatch(any(), anyInt())).thenReturn(500, 200, 0);
        when(archiveMapper.deleteBatch(any(), anyInt())).thenReturn(500, 200);

        int moved = service.archiveExpired();

        assertThat(moved).isEqualTo(700);
        verify(archiveMapper, times(3)).copyBatch(any(), anyInt());
        verify(archiveMapper, times(2)).deleteBatch(any(), anyInt());

        ArgumentCaptor<LocalDateTime> cutoff = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(archiveMapper, times(3)).copyBatch(cutoff.capture(), anyInt());
        LocalDateTime expected = LocalDateTime.now().minusDays(90);
        assertThat(cutoff.getValue()).isAfter(expected.minusMinutes(5))
                .isBefore(expected.plusMinutes(5));
    }

    @Test
    void archiveShouldStopImmediatelyWhenNothingToMove() {
        when(archiveMapper.copyBatch(any(), anyInt())).thenReturn(0);

        int moved = service.archiveExpired();

        assertThat(moved).isZero();
        verify(archiveMapper, never()).deleteBatch(any(), anyInt());
    }

    @Test
    void retentionDaysShouldHaveLowerBound() {
        properties.setRetentionDays(0);
        when(archiveMapper.copyBatch(any(), anyInt())).thenReturn(0);

        service.archiveExpired();

        ArgumentCaptor<LocalDateTime> cutoff = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(archiveMapper).copyBatch(cutoff.capture(), anyInt());
        // 保留天数下限为 1 天，避免误删当天日志
        assertThat(cutoff.getValue()).isAfter(LocalDateTime.now().minusDays(2));
    }
}
