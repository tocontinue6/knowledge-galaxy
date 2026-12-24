package com.researchos.reference.download.batch;

import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.researchos.audit.AuditService;
import com.researchos.common.exception.BusinessException;
import com.researchos.literature.Paper;
import com.researchos.literature.PaperService;
import com.researchos.reference.ReferencePaper;
import com.researchos.reference.download.ReferenceDownloadProperties;
import com.researchos.reference.download.ReferenceDownloadService;
import com.researchos.reference.download.ReferenceDownloadService.DownloadOutcome;
import com.researchos.reference.download.batch.mapper.ReferenceDownloadTaskItemMapper;
import com.researchos.reference.download.batch.mapper.ReferenceDownloadTaskMapper;
import com.researchos.reference.dto.ReferenceDownloadTaskResponse;
import com.researchos.reference.dto.ReferencePaperResponse;
import com.researchos.reference.mapper.ReferencePaperMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReferenceDownloadBatchServiceTest {

    @Mock
    private PaperService paperService;
    @Mock
    private ReferencePaperMapper referencePaperMapper;
    @Mock
    private ReferenceDownloadTaskMapper taskMapper;
    @Mock
    private ReferenceDownloadTaskItemMapper itemMapper;
    @Mock
    private ReferenceDownloadService referenceDownloadService;
    @Mock
    private AuditService auditService;

    private ReferenceDownloadProperties properties;
    private ReferenceDownloadBatchService service;

    @BeforeEach
    void setUp() {
        properties = new ReferenceDownloadProperties();
        service = new ReferenceDownloadBatchService(paperService, referencePaperMapper, taskMapper,
                itemMapper, referenceDownloadService, auditService, properties);
        lenient().when(paperService.requireAccessibleInProject(10L, 5L, 2L, "USER")).thenReturn(new Paper());
    }

    @Test
    void createsBatchTaskAndItems() {
        List<ReferencePaper> targets = List.of(matchedReference(501L, 1), matchedReference(502L, 2));
        when(referencePaperMapper.selectList(any())).thenReturn(targets);
        when(taskMapper.selectList(any())).thenReturn(List.of());
        doAnswer(invocation -> {
            ReferenceDownloadTask task = invocation.getArgument(0);
            task.setId(700L);
            return 1;
        }).when(taskMapper).insert(any(ReferenceDownloadTask.class));
        AtomicLong itemId = new AtomicLong(900L);
        doAnswer(invocation -> {
            ReferenceDownloadTaskItem item = invocation.getArgument(0);
            item.setId(itemId.getAndIncrement());
            return 1;
        }).when(itemMapper).insert(any(ReferenceDownloadTaskItem.class));

        ReferenceDownloadTaskResponse response = service.requestBatch(10L, 5L, List.of(501L, 502L, 501L), 2L, "USER");

        assertThat(response.id()).isEqualTo(700L);
        assertThat(response.taskStatus()).isEqualTo("PENDING");
        assertThat(response.totalCount()).isEqualTo(2);
        assertThat(response.successCount()).isZero();
        assertThat(response.failedCount()).isZero();
        assertThat(response.pendingCount()).isEqualTo(2);
        assertThat(response.progress()).isZero();
        assertThat(response.items()).hasSize(2);
        assertThat(response.items().get(0).status()).isEqualTo("PENDING");
        assertThat(response.items().get(0).referencePaperId()).isEqualTo(501L);
        assertThat(response.items().get(0).title()).isEqualTo("Title 501");

        ArgumentCaptor<ReferenceDownloadTask> taskCaptor = ArgumentCaptor.forClass(ReferenceDownloadTask.class);
        verify(taskMapper).insert(taskCaptor.capture());
        assertThat(taskCaptor.getValue().getUserId()).isEqualTo(2L);
        assertThat(taskCaptor.getValue().getRoleCode()).isEqualTo("USER");
        assertThat(taskCaptor.getValue().getPendingCount()).isEqualTo(2);
        verify(itemMapper, times(2)).insert(any(ReferenceDownloadTaskItem.class));
        verify(auditService).record(eq(2L), eq("REFERENCE_DOWNLOAD_BATCH_REQUEST"), eq("PAPER"),
                eq(5L), anyMap());
    }

    @Test
    void reusesActiveTaskWhenRequestedReferencesAlreadyCovered() {
        ReferenceDownloadTask active = task(700L, "RUNNING", 1, 0, 1, 0);
        when(referencePaperMapper.selectList(any())).thenReturn(List.of(matchedReference(501L, 1)));
        when(taskMapper.selectList(any())).thenReturn(List.of(active));
        ReferenceDownloadTaskItem activeItem = item(900L, 700L, 501L, "PENDING");
        when(itemMapper.selectList(any())).thenReturn(List.of(activeItem));

        ReferenceDownloadTaskResponse response = service.requestBatch(10L, 5L, List.of(501L), 2L, "USER");

        assertThat(response.id()).isEqualTo(700L);
        assertThat(response.taskStatus()).isEqualTo("RUNNING");
        verify(taskMapper, never()).insert(any(ReferenceDownloadTask.class));
        verify(itemMapper, never()).insert(any(ReferenceDownloadTaskItem.class));
    }

    @Test
    void rejectsDifferentSelectionWhileActiveTaskRunning() {
        ReferenceDownloadTask active = task(700L, "RUNNING", 1, 0, 1, 0);
        when(referencePaperMapper.selectList(any())).thenReturn(List.of(matchedReference(501L, 1)));
        when(taskMapper.selectList(any())).thenReturn(List.of(active));
        when(itemMapper.selectList(any())).thenReturn(List.of(item(900L, 700L, 502L, "PENDING")));

        assertThatThrownBy(() -> service.requestBatch(10L, 5L, List.of(501L), 2L, "USER"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("进行中的引用论文下载任务");

        verify(taskMapper, never()).insert(any(ReferenceDownloadTask.class));
    }

    @Test
    void rejectsUnmatchedReferenceAndUnknownReference() {
        ReferencePaper unmatched = matchedReference(501L, 1);
        unmatched.setMatchStatus("UNMATCHED");
        when(referencePaperMapper.selectList(any())).thenReturn(List.of(unmatched));

        assertThatThrownBy(() -> service.requestBatch(10L, 5L, List.of(501L), 2L, "USER"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("尚未完成可靠匹配");

        when(referencePaperMapper.selectList(any())).thenReturn(List.of());
        assertThatThrownBy(() -> service.requestBatch(10L, 5L, List.of(501L), 2L, "USER"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("不属于当前核心论文");
        verify(taskMapper, never()).insert(any(ReferenceDownloadTask.class));
    }

    @Test
    void rejectsEmptySelection() {
        assertThatThrownBy(() -> service.requestBatch(10L, 5L, List.of(), 2L, "USER"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("请选择需要下载的引用文献");
        verify(referencePaperMapper, never()).selectList(any());
    }

    @Test
    void returnsTaskProgressAndItemMetadata() {
        ReferenceDownloadTask task = task(700L, "RUNNING", 2, 1, 0, 1);
        when(taskMapper.selectOne(any())).thenReturn(task);
        when(itemMapper.selectList(any())).thenReturn(List.of(
                item(900L, 700L, 501L, "SUCCESS"),
                item(901L, 700L, 502L, "DOWNLOADING")));
        when(referencePaperMapper.selectList(any())).thenReturn(List.of(
                matchedReference(501L, 1), matchedReference(502L, 2)));

        ReferenceDownloadTaskResponse response = service.getTask(10L, 5L, 700L, 2L, "USER");

        assertThat(response.totalCount()).isEqualTo(2);
        assertThat(response.successCount()).isEqualTo(1);
        assertThat(response.pendingCount()).isEqualTo(1);
        assertThat(response.progress()).isEqualTo(50);
        assertThat(response.items()).extracting(i -> i.title()).containsExactly("Title 501", "Title 502");
    }

    @Test
    void executeTaskProcessesTwentyReferencesIsolatesFailuresAndCountsAccurately() {
        ReferenceDownloadTask task = task(700L, "RUNNING", 20, 0, 0, 20);
        List<ReferenceDownloadTaskItem> items = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            items.add(item(900L + i, 700L, 501L + i, "PENDING"));
        }
        when(itemMapper.selectList(any())).thenReturn(items);
        when(itemMapper.update(isNull(), any())).thenReturn(1);
        when(taskMapper.update(isNull(), any())).thenReturn(1);
        when(referenceDownloadService.downloadWithOutcome(eq(10L), eq(5L), anyLong(), eq(2L), eq("USER")))
                .thenAnswer(invocation -> {
                    Long referenceId = invocation.getArgument(2);
                    if (referenceId <= 515L) {
                        return new DownloadOutcome(
                                referenceResponse(501L + (int) (referenceId - 501L), "SUCCESS", null),
                                "https://example.org/" + referenceId + ".pdf");
                    }
                    if (referenceId <= 519L) {
                        return new DownloadOutcome(
                                referenceResponse(501L + (int) (referenceId - 501L), "NO_OPEN_ACCESS",
                                        "未找到公开全文"),
                                "https://example.org/" + referenceId);
                    }
                    throw new BusinessException(com.researchos.common.result.ResultCode.BUSINESS_RULE_VIOLATION,
                            "该引用文献无可靠匹配候选，不能下载");
                });

        service.executeTask(task);

        assertThat(task.getTaskStatus()).isEqualTo("COMPLETED");
        assertThat(task.getTotalCount()).isEqualTo(20);
        assertThat(task.getSuccessCount()).isEqualTo(15);
        assertThat(task.getFailedCount()).isEqualTo(5);
        assertThat(task.getPendingCount()).isZero();
        assertThat(task.getCompletedAt()).isNotNull();
        assertThat(items.stream().filter(i -> "SUCCESS".equals(i.getStatus())).count()).isEqualTo(15);
        assertThat(items.stream().filter(i -> "NO_OPEN_ACCESS".equals(i.getStatus())).count()).isEqualTo(4);
        assertThat(items.stream().filter(i -> "DOWNLOAD_FAILED".equals(i.getStatus())).count()).isEqualTo(1);
        assertThat(items.get(0).getSourceUrl()).isEqualTo("https://example.org/501.pdf");
        assertThat(items.get(0).getCompletedAt()).isNotNull();
        ReferenceDownloadTaskItem unavailable = items.get(15);
        assertThat(unavailable.getFailureReason()).isEqualTo("未找到公开全文");
        ReferenceDownloadTaskItem failed = items.get(19);
        assertThat(failed.getFailureReason()).contains("无可靠匹配候选");
        verify(referenceDownloadService, times(20)).downloadWithOutcome(eq(10L), eq(5L), anyLong(), eq(2L), eq("USER"));
        verify(referencePaperMapper, times(1)).update(isNull(), any());
        verify(auditService).record(eq(2L), eq("REFERENCE_DOWNLOAD_BATCH_COMPLETED"), eq("PAPER"),
                eq(5L), anyMap());
    }

    @Test
    void retryReopensCompletedTaskAndResetsFailedItem() {
        ReferenceDownloadTask task = task(700L, "COMPLETED", 2, 1, 1, 0);
        ReferenceDownloadTaskItem failedItem = item(901L, 700L, 502L, "DOWNLOAD_FAILED");
        failedItem.setRetryCount(0);
        failedItem.setFailureReason("网络错误");
        when(taskMapper.selectOne(any())).thenReturn(task);
        when(itemMapper.selectOne(any())).thenReturn(failedItem);
        when(itemMapper.selectList(any())).thenReturn(List.of(item(900L, 700L, 501L, "SUCCESS"), failedItem));
        when(referencePaperMapper.selectList(any())).thenReturn(List.of(
                matchedReference(501L, 1), matchedReference(502L, 2)));
        when(itemMapper.update(isNull(), any())).thenReturn(1);
        when(taskMapper.update(isNull(), any())).thenReturn(1);

        ReferenceDownloadTaskResponse response = service.retryItem(10L, 5L, 700L, 901L, 2L, "USER");

        assertThat(response.taskStatus()).isEqualTo("PENDING");
        assertThat(response.pendingCount()).isEqualTo(1);
        assertThat(response.failedCount()).isZero();
        assertThat(response.successCount()).isEqualTo(1);
        assertThat(response.completedAt()).isNull();
        com.researchos.reference.dto.ReferenceDownloadTaskItemResponse resetItem = response.items().stream()
                .filter(i -> i.id().equals(901L)).findFirst().orElseThrow();
        assertThat(resetItem.status()).isEqualTo("PENDING");
        assertThat(resetItem.retryCount()).isEqualTo(1);
        assertThat(resetItem.failureReason()).isNull();
        verify(itemMapper).update(isNull(), any());
        verify(taskMapper, times(2)).update(isNull(), any());
        verify(auditService).record(eq(2L), eq("REFERENCE_DOWNLOAD_RETRY"), eq("PAPER"), eq(5L), anyMap());
    }

    @Test
    void retryRejectsSuccessOrRunningTaskOrRetryLimit() {
        ReferenceDownloadTask completed = task(700L, "COMPLETED", 1, 1, 0, 0);
        ReferenceDownloadTaskItem successItem = item(900L, 700L, 501L, "SUCCESS");
        when(taskMapper.selectOne(any())).thenReturn(completed);
        when(itemMapper.selectOne(any())).thenReturn(successItem);
        assertThatThrownBy(() -> service.retryItem(10L, 5L, 700L, 900L, 2L, "USER"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("已获取成功");

        ReferenceDownloadTask running = task(701L, "RUNNING", 1, 0, 0, 1);
        ReferenceDownloadTaskItem failedItem = item(901L, 701L, 502L, "DOWNLOAD_FAILED");
        when(taskMapper.selectOne(any())).thenReturn(running);
        when(itemMapper.selectOne(any())).thenReturn(failedItem);
        assertThatThrownBy(() -> service.retryItem(10L, 5L, 701L, 901L, 2L, "USER"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("正在执行");

        ReferenceDownloadTask completedWithLimit = task(702L, "COMPLETED", 1, 0, 1, 0);
        ReferenceDownloadTaskItem maxedItem = item(902L, 702L, 503L, "DOWNLOAD_FAILED");
        maxedItem.setRetryCount(3);
        properties.setBatchMaxItemRetries(3);
        when(taskMapper.selectOne(any())).thenReturn(completedWithLimit);
        when(itemMapper.selectOne(any())).thenReturn(maxedItem);
        assertThatThrownBy(() -> service.retryItem(10L, 5L, 702L, 902L, 2L, "USER"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("重试次数已达上限");
        verify(itemMapper, never()).update(isNull(), any());
    }

    @Test
    void recoversRunningTaskAndDownloadingItems() {
        ReferenceDownloadTask task = task(700L, "RUNNING", 3, 0, 0, 3);
        ReferenceDownloadTaskItem downloading = item(900L, 700L, 501L, "DOWNLOADING");
        ReferenceDownloadTaskItem success = item(901L, 700L, 502L, "SUCCESS");
        ReferenceDownloadTaskItem pending = item(902L, 700L, 503L, "PENDING");
        when(taskMapper.selectList(any())).thenReturn(List.of(task));
        when(itemMapper.selectList(any())).thenReturn(List.of(downloading, success, pending));
        when(itemMapper.update(isNull(), any())).thenReturn(1);
        when(taskMapper.update(isNull(), any())).thenReturn(1);

        service.recoverInterruptedTasks();

        assertThat(task.getTaskStatus()).isEqualTo("PENDING");
        assertThat(task.getSuccessCount()).isEqualTo(1);
        assertThat(task.getPendingCount()).isEqualTo(2);
        assertThat(task.getFailedCount()).isZero();
        assertThat(downloading.getStatus()).isEqualTo("PENDING");
        assertThat(downloading.getStartedAt()).isNull();
        verify(itemMapper).update(isNull(), any());
        verify(referencePaperMapper).update(isNull(), any());
        verify(taskMapper, times(2)).update(isNull(), any());
    }

    @Test
    void claimNextTaskMarksPendingTaskRunning() {
        ReferenceDownloadTask task = task(700L, "PENDING", 1, 0, 0, 1);
        when(taskMapper.selectList(any())).thenReturn(List.of(task));
        when(taskMapper.update(isNull(), any())).thenReturn(1);

        ReferenceDownloadTask claimed = service.claimNextTask();

        assertThat(claimed).isNotNull();
        assertThat(claimed.getId()).isEqualTo(700L);
        assertThat(claimed.getTaskStatus()).isEqualTo("RUNNING");
        assertThat(claimed.getStartedAt()).isNotNull();
        ArgumentCaptor<UpdateWrapper<ReferenceDownloadTask>> wrapperCaptor =
                ArgumentCaptor.forClass(UpdateWrapper.class);
        verify(taskMapper).update(isNull(), wrapperCaptor.capture());
        assertThat(wrapperCaptor.getValue().getParamNameValuePairs().values()).contains("RUNNING");
    }

    @Test
    void fatalTaskErrorMarksTaskFailedAndPendingItemsFailed() {
        ReferenceDownloadTask task = task(700L, "RUNNING", 1, 0, 0, 1);
        ReferenceDownloadTaskItem pending = item(900L, 700L, 501L, "PENDING");
        when(itemMapper.selectList(any()))
                .thenThrow(new RuntimeException("数据库异常"))
                .thenReturn(List.of(pending));
        when(itemMapper.update(isNull(), any())).thenReturn(1);
        when(taskMapper.update(isNull(), any())).thenReturn(1);

        service.executeTask(task);

        assertThat(task.getTaskStatus()).isEqualTo("FAILED");
        assertThat(task.getErrorMessage()).contains("数据库异常");
        assertThat(task.getFailedCount()).isEqualTo(1);
        assertThat(task.getPendingCount()).isZero();
        assertThat(pending.getStatus()).isEqualTo("DOWNLOAD_FAILED");
        assertThat(pending.getFailureReason()).contains("任务执行失败").contains("数据库异常");
        verify(auditService).record(eq(2L), eq("REFERENCE_DOWNLOAD_BATCH_FAILED"), eq("PAPER"),
                eq(5L), anyMap());
    }

    private ReferencePaper matchedReference(Long id, int index) {
        ReferencePaper reference = new ReferencePaper();
        reference.setId(id);
        reference.setProjectId(10L);
        reference.setCorePaperId(5L);
        reference.setReferenceIndex(index);
        reference.setTitle("Title " + id);
        reference.setMatchStatus("MATCHED");
        reference.setMatchConfidence("HIGH");
        reference.setDownloadStatus("PENDING");
        reference.setDeleted(0L);
        return reference;
    }

    private ReferenceDownloadTask task(Long id, String status, int total, int success, int failed, int pending) {
        ReferenceDownloadTask task = new ReferenceDownloadTask();
        task.setId(id);
        task.setProjectId(10L);
        task.setCorePaperId(5L);
        task.setUserId(2L);
        task.setRoleCode("USER");
        task.setTotalCount(total);
        task.setSuccessCount(success);
        task.setFailedCount(failed);
        task.setPendingCount(pending);
        task.setTaskStatus(status);
        task.setDeleted(0L);
        return task;
    }

    private ReferenceDownloadTaskItem item(Long id, Long taskId, Long referenceId, String status) {
        ReferenceDownloadTaskItem item = new ReferenceDownloadTaskItem();
        item.setId(id);
        item.setTaskId(taskId);
        item.setReferencePaperId(referenceId);
        item.setStatus(status);
        item.setRetryCount(0);
        item.setDeleted(0L);
        return item;
    }

    private ReferencePaperResponse referenceResponse(Long id, String downloadStatus, String failureReason) {
        return new ReferencePaperResponse(
                id, 10L, 5L, "REFERENCE", 1, null, "Title " + id, List.of(), null, null,
                null, null, null, null, null, null, null, null, List.of(), "MATCHED",
                "CROSSREF", "HIGH", null, null, null, null, null, null, null, null,
                null, null, null, downloadStatus, null, null, null, null, failureReason, null,
                null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null);
    }
}
