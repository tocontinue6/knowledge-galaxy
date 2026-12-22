package com.researchos.reference.download.batch;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.researchos.audit.AuditService;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.literature.PaperService;
import com.researchos.reference.ReferencePaper;
import com.researchos.reference.download.ReferenceDownloadProperties;
import com.researchos.reference.download.ReferenceDownloadService;
import com.researchos.reference.download.ReferenceDownloadService.DownloadOutcome;
import com.researchos.reference.download.batch.mapper.ReferenceDownloadTaskItemMapper;
import com.researchos.reference.download.batch.mapper.ReferenceDownloadTaskMapper;
import com.researchos.reference.dto.ReferenceDownloadTaskItemResponse;
import com.researchos.reference.dto.ReferenceDownloadTaskResponse;
import com.researchos.reference.dto.ReferencePaperResponse;
import com.researchos.reference.mapper.ReferencePaperMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 引用论文后台批量下载（阶段 7）：
 * 1. 批量任务与明细持久化到 MySQL，引用文献记录与下载任务分离；
 * 2. 同一核心论文仅允许一个进行中的批量任务，重复请求返回已有任务，防止重复任务；
 * 3. 逐篇调用单篇下载服务（内部幂等校验，防止重复下载），单篇失败隔离不影响其他条目；
 * 4. 支持失败条目单篇重试，任务计数与明细状态实时更新；
 * 5. 服务重启后恢复 RUNNING 任务、DOWNLOADING 明细与残留的引用文献下载中状态。
 */
@Service
public class ReferenceDownloadBatchService {

    private static final Logger log = LoggerFactory.getLogger(ReferenceDownloadBatchService.class);

    public static final String TASK_STATUS_PENDING = "PENDING";
    public static final String TASK_STATUS_RUNNING = "RUNNING";
    public static final String TASK_STATUS_COMPLETED = "COMPLETED";
    public static final String TASK_STATUS_FAILED = "FAILED";

    private static final Set<String> ACTIVE_TASK_STATUSES = Set.of(TASK_STATUS_PENDING, TASK_STATUS_RUNNING);
    private static final Set<String> NON_TERMINAL_ITEM_STATUSES = Set.of(
            ReferenceDownloadService.STATUS_PENDING, ReferenceDownloadService.STATUS_DOWNLOADING);
    private static final int MAX_BATCH_REFERENCES = 200;
    private static final int MAX_SOURCE_URL_CHARS = 1024;
    private static final int MAX_FAILURE_REASON_CHARS = 1000;
    private static final int MAX_REFERENCE_REASON_CHARS = 500;
    private static final int MAX_TASK_ERROR_CHARS = 500;

    private final PaperService paperService;
    private final ReferencePaperMapper referencePaperMapper;
    private final ReferenceDownloadTaskMapper taskMapper;
    private final ReferenceDownloadTaskItemMapper itemMapper;
    private final ReferenceDownloadService referenceDownloadService;
    private final AuditService auditService;
    private final ReferenceDownloadProperties properties;
    private final Object taskCreationLock = new Object();

    public ReferenceDownloadBatchService(PaperService paperService, ReferencePaperMapper referencePaperMapper,
                                         ReferenceDownloadTaskMapper taskMapper,
                                         ReferenceDownloadTaskItemMapper itemMapper,
                                         ReferenceDownloadService referenceDownloadService,
                                         AuditService auditService, ReferenceDownloadProperties properties) {
        this.paperService = paperService;
        this.referencePaperMapper = referencePaperMapper;
        this.taskMapper = taskMapper;
        this.itemMapper = itemMapper;
        this.referenceDownloadService = referenceDownloadService;
        this.auditService = auditService;
        this.properties = properties;
    }

    // ------------------------------------------------------------------ 接口用例

    /**
     * 发起批量下载任务。同一核心论文存在进行中任务时：
     * 请求条目均已包含在现有任务中则直接复用返回，否则提示等待，避免重复任务。
     */
    public ReferenceDownloadTaskResponse requestBatch(Long projectId, Long corePaperId, List<Long> referenceIds,
                                                      Long userId, String roleCode) {
        paperService.requireAccessibleInProject(projectId, corePaperId, userId, roleCode);
        List<Long> selectedIds = normalizeSelection(referenceIds);
        List<ReferencePaper> targets = loadValidatedTargets(projectId, corePaperId, selectedIds);

        synchronized (taskCreationLock) {
            ReferenceDownloadTask active = findActiveTask(projectId, corePaperId);
            if (active != null) {
                List<ReferenceDownloadTaskItem> activeItems = loadItems(active.getId());
                Set<Long> activeReferenceIds = new LinkedHashSet<>();
                for (ReferenceDownloadTaskItem item : activeItems) {
                    activeReferenceIds.add(item.getReferencePaperId());
                }
                if (activeReferenceIds.containsAll(selectedIds)) {
                    log.info("复用进行中的引用论文批量下载任务 taskId={} projectId={} corePaperId={}",
                            active.getId(), projectId, corePaperId);
                    return toResponse(active, activeItems);
                }
                throw new BusinessException(ResultCode.STATE_CONFLICT,
                        "当前论文已有进行中的引用论文下载任务，请等待完成后再发起新的下载");
            }

            ReferenceDownloadTask task = new ReferenceDownloadTask();
            task.setProjectId(projectId);
            task.setCorePaperId(corePaperId);
            task.setUserId(userId);
            task.setRoleCode(roleCode);
            task.setTotalCount(targets.size());
            task.setSuccessCount(0);
            task.setFailedCount(0);
            task.setPendingCount(targets.size());
            task.setTaskStatus(TASK_STATUS_PENDING);
            task.setCreatedBy(userId);
            task.setUpdatedBy(userId);
            task.setDeleted(0L);
            LocalDateTime now = LocalDateTime.now();
            task.setCreatedAt(now);
            task.setUpdatedAt(now);
            taskMapper.insert(task);

            List<ReferenceDownloadTaskItem> items = new ArrayList<>();
            try {
                for (ReferencePaper reference : targets) {
                    ReferenceDownloadTaskItem item = new ReferenceDownloadTaskItem();
                    item.setTaskId(task.getId());
                    item.setReferencePaperId(reference.getId());
                    item.setStatus(ReferenceDownloadService.STATUS_PENDING);
                    item.setRetryCount(0);
                    item.setDeleted(0L);
                    itemMapper.insert(item);
                    items.add(item);
                }
            } catch (RuntimeException ex) {
                cleanupFailedCreation(task.getId());
                throw ex;
            }

            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("taskId", task.getId());
            detail.put("corePaperId", corePaperId);
            detail.put("totalCount", targets.size());
            auditService.record(userId, "REFERENCE_DOWNLOAD_BATCH_REQUEST", "PAPER", corePaperId, detail);
            log.info("引用论文批量下载任务已创建 taskId={} projectId={} corePaperId={} total={}",
                    task.getId(), projectId, corePaperId, targets.size());
            return toResponse(task, items);
        }
    }

    public ReferenceDownloadTaskResponse getTask(Long projectId, Long corePaperId, Long taskId,
                                                 Long userId, String roleCode) {
        paperService.requireAccessibleInProject(projectId, corePaperId, userId, roleCode);
        ReferenceDownloadTask task = requireTask(projectId, corePaperId, taskId);
        return toResponse(task, loadItems(taskId));
    }

    /** 查询当前核心论文进行中的批量下载任务；没有则返回 null。 */
    public ReferenceDownloadTaskResponse getActiveTask(Long projectId, Long corePaperId,
                                                       Long userId, String roleCode) {
        paperService.requireAccessibleInProject(projectId, corePaperId, userId, roleCode);
        ReferenceDownloadTask active = findActiveTask(projectId, corePaperId);
        if (active == null) {
            return null;
        }
        return toResponse(active, loadItems(active.getId()));
    }

    /**
     * 失败条目单篇重试：重置条目为 PENDING、重试次数 +1，重新打开已完成/失败任务，
     * 由后台 Worker 逐篇重新执行。
     */
    public ReferenceDownloadTaskResponse retryItem(Long projectId, Long corePaperId, Long taskId, Long itemId,
                                                   Long userId, String roleCode) {
        paperService.requireAccessibleInProject(projectId, corePaperId, userId, roleCode);
        synchronized (taskCreationLock) {
            ReferenceDownloadTask task = requireTask(projectId, corePaperId, taskId);
            ReferenceDownloadTaskItem item = itemMapper.selectOne(new LambdaQueryWrapper<ReferenceDownloadTaskItem>()
                    .eq(ReferenceDownloadTaskItem::getId, itemId)
                    .eq(ReferenceDownloadTaskItem::getTaskId, taskId)
                    .eq(ReferenceDownloadTaskItem::getDeleted, 0L));
            if (item == null) {
                throw new BusinessException(ResultCode.NOT_FOUND, "下载任务明细不存在");
            }
            String status = item.getStatus();
            if (ReferenceDownloadService.SUCCESS_STATUSES.contains(status)) {
                throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "该条目已获取成功，无需重试");
            }
            if (NON_TERMINAL_ITEM_STATUSES.contains(status)) {
                throw new BusinessException(ResultCode.STATE_CONFLICT, "该条目正在等待或下载中，暂不能重试");
            }
            if (!ReferenceDownloadService.FAILURE_STATUSES.contains(status)) {
                throw new BusinessException(ResultCode.STATE_CONFLICT, "当前条目状态不支持重试");
            }
            if (ACTIVE_TASK_STATUSES.contains(task.getTaskStatus())) {
                throw new BusinessException(ResultCode.STATE_CONFLICT,
                        "批量下载任务正在执行，请等待完成后再重试失败条目");
            }
            int retryCount = item.getRetryCount() == null ? 0 : item.getRetryCount();
            int maxRetries = Math.max(0, properties.getBatchMaxItemRetries());
            if (retryCount >= maxRetries) {
                throw new BusinessException(ResultCode.STATE_CONFLICT,
                        "该条目重试次数已达上限（" + maxRetries + " 次）");
            }

            LocalDateTime now = LocalDateTime.now();
            itemMapper.update(null, new UpdateWrapper<ReferenceDownloadTaskItem>()
                    .eq("id", item.getId())
                    .eq("task_id", taskId)
                    .set("status", ReferenceDownloadService.STATUS_PENDING)
                    .set("retry_count", retryCount + 1)
                    .set("source_url", null)
                    .set("failure_reason", null)
                    .set("started_at", null)
                    .set("completed_at", null)
                    .set("updated_at", now));
            item.setStatus(ReferenceDownloadService.STATUS_PENDING);
            item.setRetryCount(retryCount + 1);
            item.setSourceUrl(null);
            item.setFailureReason(null);
            item.setStartedAt(null);
            item.setCompletedAt(null);

            if (!TASK_STATUS_PENDING.equals(task.getTaskStatus())) {
                taskMapper.update(null, new UpdateWrapper<ReferenceDownloadTask>()
                        .eq("id", task.getId())
                        .eq("project_id", projectId)
                        .eq("core_paper_id", corePaperId)
                        .set("task_status", TASK_STATUS_PENDING)
                        .set("error_message", null)
                        .set("started_at", null)
                        .set("completed_at", null)
                        .set("updated_at", now)
                        .set("updated_by", userId));
                task.setTaskStatus(TASK_STATUS_PENDING);
                task.setErrorMessage(null);
                task.setStartedAt(null);
                task.setCompletedAt(null);
            }

            List<ReferenceDownloadTaskItem> items = loadItems(taskId);
            if (items.isEmpty()) {
                items = List.of(item);
            }
            refreshCountsFromItems(task, items, userId);
            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("taskId", taskId);
            detail.put("itemId", itemId);
            detail.put("referenceId", item.getReferencePaperId());
            detail.put("retryCount", retryCount + 1);
            auditService.record(userId, "REFERENCE_DOWNLOAD_RETRY", "PAPER", corePaperId, detail);
            log.info("引用论文批量下载失败条目已重置重试 taskId={} itemId={} referenceId={} retryCount={}",
                    taskId, itemId, item.getReferencePaperId(), retryCount + 1);
            return toResponse(task, items);
        }
    }

    // ------------------------------------------------------------------ Worker 执行

    /** 原子领取一个 PENDING 批量任务并置为 RUNNING，保证同一任务不会被重复执行。 */
    public ReferenceDownloadTask claimNextTask() {
        synchronized (taskCreationLock) {
            List<ReferenceDownloadTask> pending = taskMapper.selectList(new LambdaQueryWrapper<ReferenceDownloadTask>()
                    .eq(ReferenceDownloadTask::getTaskStatus, TASK_STATUS_PENDING)
                    .eq(ReferenceDownloadTask::getDeleted, 0L)
                    .orderByAsc(ReferenceDownloadTask::getId)
                    .last("LIMIT 1"));
            if (pending == null || pending.isEmpty()) {
                return null;
            }
            ReferenceDownloadTask candidate = pending.get(0);
            LocalDateTime now = LocalDateTime.now();
            int affected = taskMapper.update(null, new UpdateWrapper<ReferenceDownloadTask>()
                    .eq("id", candidate.getId())
                    .eq("task_status", TASK_STATUS_PENDING)
                    .eq("deleted", 0L)
                    .set("task_status", TASK_STATUS_RUNNING)
                    .set("started_at", now)
                    .set("completed_at", null)
                    .set("error_message", null)
                    .set("updated_at", now));
            if (affected != 1) {
                return null;
            }
            candidate.setTaskStatus(TASK_STATUS_RUNNING);
            candidate.setStartedAt(now);
            candidate.setCompletedAt(null);
            candidate.setErrorMessage(null);
            return candidate;
        }
    }

    /**
     * 执行已领取的批量任务：逐篇下载，每篇失败隔离；全部条目终态后任务标记 COMPLETED。
     * 出现任务级异常时标记失败并保留单篇失败原因，不向外抛出影响 Worker 线程。
     */
    public void executeTask(ReferenceDownloadTask task) {
        if (task == null || task.getId() == null) {
            return;
        }
        try {
            doExecuteTask(task);
        } catch (RuntimeException ex) {
            log.error("引用论文批量下载任务执行异常 taskId={}", task.getId(), ex);
            failTask(task, "下载任务执行失败：" + safeMessage(ex));
        }
    }

    private void doExecuteTask(ReferenceDownloadTask task) {
        Long projectId = task.getProjectId();
        Long corePaperId = task.getCorePaperId();
        Long userId = task.getUserId();
        if (projectId == null || corePaperId == null || userId == null) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "批量下载任务缺少项目、核心论文或用户");
        }
        resetDownloadingItemsToPending(task);

        List<ReferenceDownloadTaskItem> items = loadItems(task.getId());
        for (ReferenceDownloadTaskItem item : items) {
            if (!ReferenceDownloadService.STATUS_PENDING.equals(item.getStatus())) {
                continue;
            }
            if (!markItemDownloading(task, item)) {
                refreshItemFromDb(items, item);
                refreshCountsFromItems(task, items, userId);
                continue;
            }
            ItemResult result = processItem(task, item);
            applyItemResult(task, item, result);
            refreshCountsFromItems(task, items, userId);
        }

        refreshCountsFromItems(task, items, userId);
        if (task.getPendingCount() == null || task.getPendingCount() == 0) {
            completeTask(task);
        } else {
            failTask(task, "仍有 " + task.getPendingCount() + " 个条目未能执行，请重试");
        }
    }

    private ItemResult processItem(ReferenceDownloadTask task, ReferenceDownloadTaskItem item) {
        String reasonFallback = "该引用文献无法下载";
        try {
            DownloadOutcome outcome = referenceDownloadService.downloadWithOutcome(
                    task.getProjectId(), task.getCorePaperId(), item.getReferencePaperId(),
                    task.getUserId(), task.getRoleCode());
            ReferencePaperResponse response = outcome.reference();
            String status = response.downloadStatus();
            if (ReferenceDownloadService.SUCCESS_STATUSES.contains(status)) {
                return new ItemResult(ReferenceDownloadService.STATUS_SUCCESS, outcome.sourceUrl(), null);
            }
            String normalized = status != null && ReferenceDownloadService.FAILURE_STATUSES.contains(status)
                    ? status : ReferenceDownloadService.STATUS_DOWNLOAD_FAILED;
            String reason = response.failureReason() == null || response.failureReason().isBlank()
                    ? "下载失败" : response.failureReason();
            return new ItemResult(normalized, outcome.sourceUrl(), reason);
        } catch (BusinessException ex) {
            String reason = ex.getMessage() == null || ex.getMessage().isBlank()
                    ? reasonFallback : ex.getMessage();
            markReferenceFailed(task, item.getReferencePaperId(), reason);
            return new ItemResult(ReferenceDownloadService.STATUS_DOWNLOAD_FAILED, null, reason);
        } catch (RuntimeException ex) {
            log.warn("批量下载单篇异常 taskId={} itemId={} referenceId={} error={}",
                    task.getId(), item.getId(), item.getReferencePaperId(), safeMessage(ex));
            String reason = "下载失败：" + safeMessage(ex);
            markReferenceFailed(task, item.getReferencePaperId(), reason);
            return new ItemResult(ReferenceDownloadService.STATUS_DOWNLOAD_FAILED, null, reason);
        }
    }

    private void markReferenceFailed(ReferenceDownloadTask task, Long referenceId, String reason) {
        if (task == null || referenceId == null) {
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        try {
            referencePaperMapper.update(null, new UpdateWrapper<ReferencePaper>()
                    .eq("id", referenceId)
                    .eq("project_id", task.getProjectId())
                    .eq("core_paper_id", task.getCorePaperId())
                    .eq("deleted", 0L)
                    .set("download_status", ReferenceDownloadService.STATUS_DOWNLOAD_FAILED)
                    .set("file_id", null)
                    .set("file_path", null)
                    .set("file_source", null)
                    .set("version_type", null)
                    .set("failure_reason", truncate(reason, MAX_REFERENCE_REASON_CHARS))
                    .set("updated_at", now)
                    .set("updated_by", task.getUserId()));
        } catch (RuntimeException ex) {
            log.warn("回写引用文献下载失败状态异常 referenceId={} error={}", referenceId, safeMessage(ex));
        }
    }

    private boolean markItemDownloading(ReferenceDownloadTask task, ReferenceDownloadTaskItem item) {
        LocalDateTime now = LocalDateTime.now();
        int affected = itemMapper.update(null, new UpdateWrapper<ReferenceDownloadTaskItem>()
                .eq("id", item.getId())
                .eq("task_id", task.getId())
                .eq("status", ReferenceDownloadService.STATUS_PENDING)
                .eq("deleted", 0L)
                .set("status", ReferenceDownloadService.STATUS_DOWNLOADING)
                .set("started_at", now)
                .set("completed_at", null)
                .set("updated_at", now));
        if (affected != 1) {
            return false;
        }
        item.setStatus(ReferenceDownloadService.STATUS_DOWNLOADING);
        item.setStartedAt(now);
        item.setCompletedAt(null);
        return true;
    }

    private void refreshItemFromDb(List<ReferenceDownloadTaskItem> items, ReferenceDownloadTaskItem item) {
        if (item.getId() == null) {
            return;
        }
        ReferenceDownloadTaskItem latest = itemMapper.selectById(item.getId());
        if (latest != null) {
            for (int index = 0; index < items.size(); index++) {
                if (Objects.equals(items.get(index).getId(), item.getId())) {
                    items.set(index, latest);
                    return;
                }
            }
        }
    }

    private void applyItemResult(ReferenceDownloadTask task, ReferenceDownloadTaskItem item, ItemResult result) {
        LocalDateTime now = LocalDateTime.now();
        String sourceUrl = truncate(result.sourceUrl(), MAX_SOURCE_URL_CHARS);
        String failureReason = truncate(result.failureReason(), MAX_FAILURE_REASON_CHARS);
        itemMapper.update(null, new UpdateWrapper<ReferenceDownloadTaskItem>()
                .eq("id", item.getId())
                .eq("task_id", task.getId())
                .set("status", result.status())
                .set("source_url", sourceUrl)
                .set("failure_reason", failureReason)
                .set("completed_at", now)
                .set("updated_at", now));
        item.setStatus(result.status());
        item.setSourceUrl(sourceUrl);
        item.setFailureReason(failureReason);
        item.setCompletedAt(now);
    }

    private void refreshCountsFromItems(ReferenceDownloadTask task, List<ReferenceDownloadTaskItem> items,
                                        Long userId) {
        List<ReferenceDownloadTaskItem> safeItems = items == null ? List.of() : items;
        int total = safeItems.size();
        int success = 0;
        int pending = 0;
        for (ReferenceDownloadTaskItem item : safeItems) {
            String status = item.getStatus();
            if (ReferenceDownloadService.SUCCESS_STATUSES.contains(status)) {
                success++;
            } else if (NON_TERMINAL_ITEM_STATUSES.contains(status)) {
                pending++;
            }
        }
        int failed = Math.max(0, total - success - pending);
        task.setTotalCount(total);
        task.setSuccessCount(success);
        task.setFailedCount(failed);
        task.setPendingCount(pending);
        taskMapper.update(null, new UpdateWrapper<ReferenceDownloadTask>()
                .eq("id", task.getId())
                .eq("project_id", task.getProjectId())
                .eq("core_paper_id", task.getCorePaperId())
                .set("total_count", total)
                .set("success_count", success)
                .set("failed_count", failed)
                .set("pending_count", pending)
                .set("updated_at", LocalDateTime.now())
                .set("updated_by", userId));
    }

    private void completeTask(ReferenceDownloadTask task) {
        LocalDateTime now = LocalDateTime.now();
        taskMapper.update(null, new UpdateWrapper<ReferenceDownloadTask>()
                .eq("id", task.getId())
                .eq("task_status", TASK_STATUS_RUNNING)
                .set("task_status", TASK_STATUS_COMPLETED)
                .set("pending_count", 0)
                .set("error_message", null)
                .set("completed_at", now)
                .set("updated_at", now));
        task.setTaskStatus(TASK_STATUS_COMPLETED);
        task.setPendingCount(0);
        task.setErrorMessage(null);
        task.setCompletedAt(now);
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("taskId", task.getId());
        detail.put("totalCount", task.getTotalCount());
        detail.put("successCount", task.getSuccessCount());
        detail.put("failedCount", task.getFailedCount());
        auditService.record(task.getUserId(), "REFERENCE_DOWNLOAD_BATCH_COMPLETED", "PAPER",
                task.getCorePaperId(), detail);
        log.info("引用论文批量下载任务完成 taskId={} projectId={} corePaperId={} total={} success={} failed={}",
                task.getId(), task.getProjectId(), task.getCorePaperId(),
                task.getTotalCount(), task.getSuccessCount(), task.getFailedCount());
    }

    private void failTask(ReferenceDownloadTask task, String message) {
        String reason = truncate(message == null || message.isBlank() ? "下载任务执行失败" : message,
                MAX_TASK_ERROR_CHARS);
        LocalDateTime now = LocalDateTime.now();
        List<ReferenceDownloadTaskItem> items = loadItems(task.getId());
        for (ReferenceDownloadTaskItem item : items) {
            if (!NON_TERMINAL_ITEM_STATUSES.contains(item.getStatus())) {
                continue;
            }
            String itemReason = truncate("任务执行失败：" + reason, MAX_FAILURE_REASON_CHARS);
            itemMapper.update(null, new UpdateWrapper<ReferenceDownloadTaskItem>()
                    .eq("id", item.getId())
                    .eq("task_id", task.getId())
                    .set("status", ReferenceDownloadService.STATUS_DOWNLOAD_FAILED)
                    .set("failure_reason", itemReason)
                    .set("completed_at", now)
                    .set("updated_at", now));
            item.setStatus(ReferenceDownloadService.STATUS_DOWNLOAD_FAILED);
            item.setFailureReason(itemReason);
            item.setCompletedAt(now);
        }
        refreshCountsFromItems(task, items, task.getUserId());
        taskMapper.update(null, new UpdateWrapper<ReferenceDownloadTask>()
                .eq("id", task.getId())
                .set("task_status", TASK_STATUS_FAILED)
                .set("error_message", reason)
                .set("completed_at", now)
                .set("updated_at", now));
        task.setTaskStatus(TASK_STATUS_FAILED);
        task.setErrorMessage(reason);
        task.setCompletedAt(now);
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("taskId", task.getId());
        detail.put("errorMessage", reason);
        detail.put("failedCount", task.getFailedCount());
        auditService.record(task.getUserId(), "REFERENCE_DOWNLOAD_BATCH_FAILED", "PAPER",
                task.getCorePaperId(), detail);
        log.warn("引用论文批量下载任务失败 taskId={} reason={}", task.getId(), reason);
    }

    // ------------------------------------------------------------------ 重启恢复

    /**
     * 服务启动时恢复：RUNNING 任务回到 PENDING，DOWNLOADING 明细回到 PENDING，
     * 残留的引用文献 DOWNLOADING 状态回到 PENDING，并按明细重算任务计数。
     */
    public void recoverInterruptedTasks() {
        synchronized (taskCreationLock) {
            List<ReferenceDownloadTask> activeTasks = taskMapper.selectList(new LambdaQueryWrapper<ReferenceDownloadTask>()
                    .eq(ReferenceDownloadTask::getDeleted, 0L)
                    .in(ReferenceDownloadTask::getTaskStatus, ACTIVE_TASK_STATUSES)
                    .orderByAsc(ReferenceDownloadTask::getId));
            if (activeTasks == null || activeTasks.isEmpty()) {
                return;
            }
            for (ReferenceDownloadTask task : activeTasks) {
                recoverTask(task);
            }
        }
    }

    private void recoverTask(ReferenceDownloadTask task) {
        LocalDateTime now = LocalDateTime.now();
        List<ReferenceDownloadTaskItem> items = loadItems(task.getId());
        boolean recovered = false;
        for (ReferenceDownloadTaskItem item : items) {
            if (!ReferenceDownloadService.STATUS_DOWNLOADING.equals(item.getStatus())) {
                continue;
            }
            itemMapper.update(null, new UpdateWrapper<ReferenceDownloadTaskItem>()
                    .eq("id", item.getId())
                    .eq("task_id", task.getId())
                    .eq("status", ReferenceDownloadService.STATUS_DOWNLOADING)
                    .set("status", ReferenceDownloadService.STATUS_PENDING)
                    .set("started_at", null)
                    .set("updated_at", now));
            item.setStatus(ReferenceDownloadService.STATUS_PENDING);
            item.setStartedAt(null);
            resetReferenceDownloadingToPending(task, item.getReferencePaperId(), now);
            recovered = true;
        }
        if (TASK_STATUS_RUNNING.equals(task.getTaskStatus())) {
            taskMapper.update(null, new UpdateWrapper<ReferenceDownloadTask>()
                    .eq("id", task.getId())
                    .eq("task_status", TASK_STATUS_RUNNING)
                    .set("task_status", TASK_STATUS_PENDING)
                    .set("error_message", null)
                    .set("completed_at", null)
                    .set("updated_at", now));
            task.setTaskStatus(TASK_STATUS_PENDING);
            task.setErrorMessage(null);
            task.setCompletedAt(null);
            recovered = true;
        }
        refreshCountsFromItems(task, items, task.getUserId());
        if (recovered) {
            log.info("恢复中断的引用论文批量下载任务 taskId={} pending={}",
                    task.getId(), task.getPendingCount());
        }
    }

    private void resetDownloadingItemsToPending(ReferenceDownloadTask task) {
        LocalDateTime now = LocalDateTime.now();
        List<ReferenceDownloadTaskItem> items = loadItems(task.getId());
        for (ReferenceDownloadTaskItem item : items) {
            if (!ReferenceDownloadService.STATUS_DOWNLOADING.equals(item.getStatus())) {
                continue;
            }
            itemMapper.update(null, new UpdateWrapper<ReferenceDownloadTaskItem>()
                    .eq("id", item.getId())
                    .eq("task_id", task.getId())
                    .eq("status", ReferenceDownloadService.STATUS_DOWNLOADING)
                    .set("status", ReferenceDownloadService.STATUS_PENDING)
                    .set("started_at", null)
                    .set("updated_at", now));
            item.setStatus(ReferenceDownloadService.STATUS_PENDING);
            item.setStartedAt(null);
            resetReferenceDownloadingToPending(task, item.getReferencePaperId(), now);
        }
    }

    private void resetReferenceDownloadingToPending(ReferenceDownloadTask task, Long referenceId,
                                                    LocalDateTime now) {
        if (referenceId == null) {
            return;
        }
        try {
            referencePaperMapper.update(null, new UpdateWrapper<ReferencePaper>()
                    .eq("id", referenceId)
                    .eq("project_id", task.getProjectId())
                    .eq("core_paper_id", task.getCorePaperId())
                    .eq("download_status", ReferenceDownloadService.STATUS_DOWNLOADING)
                    .set("download_status", ReferenceDownloadService.STATUS_PENDING)
                    .set("failure_reason", null)
                    .set("updated_at", now)
                    .set("updated_by", task.getUserId()));
        } catch (RuntimeException ex) {
            log.warn("恢复引用文献下载中状态异常 referenceId={} error={}", referenceId, safeMessage(ex));
        }
    }

    // ------------------------------------------------------------------ 辅助

    private List<Long> normalizeSelection(List<Long> referenceIds) {
        if (referenceIds == null || referenceIds.isEmpty()) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "请选择需要下载的引用文献");
        }
        Set<Long> unique = new LinkedHashSet<>();
        for (Long id : referenceIds) {
            if (id != null) {
                unique.add(id);
            }
        }
        if (unique.isEmpty()) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "请选择需要下载的引用文献");
        }
        if (unique.size() > MAX_BATCH_REFERENCES) {
            throw new BusinessException(ResultCode.PARAM_INVALID,
                    "单次批量下载最多支持 " + MAX_BATCH_REFERENCES + " 篇引用文献");
        }
        return new ArrayList<>(unique);
    }

    private List<ReferencePaper> loadValidatedTargets(Long projectId, Long corePaperId, List<Long> selectedIds) {
        List<ReferencePaper> references = referencePaperMapper.selectList(new LambdaQueryWrapper<ReferencePaper>()
                .eq(ReferencePaper::getProjectId, projectId)
                .eq(ReferencePaper::getCorePaperId, corePaperId)
                .eq(ReferencePaper::getDeleted, 0L)
                .in(ReferencePaper::getId, selectedIds)
                .orderByAsc(ReferencePaper::getReferenceIndex)
                .orderByAsc(ReferencePaper::getId));
        List<ReferencePaper> safeReferences = references == null ? List.of() : references;
        if (safeReferences.size() != selectedIds.size()) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "部分引用文献不属于当前核心论文或已删除");
        }
        for (ReferencePaper reference : safeReferences) {
            if (!ReferenceDownloadService.isDownloadable(reference)) {
                int index = reference.getReferenceIndex() == null ? 0 : reference.getReferenceIndex();
                throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                        "引用文献 [" + index + "] 尚未完成可靠匹配，无法加入下载任务");
            }
        }
        return safeReferences;
    }

    private ReferenceDownloadTask findActiveTask(Long projectId, Long corePaperId) {
        List<ReferenceDownloadTask> tasks = taskMapper.selectList(new LambdaQueryWrapper<ReferenceDownloadTask>()
                .eq(ReferenceDownloadTask::getProjectId, projectId)
                .eq(ReferenceDownloadTask::getCorePaperId, corePaperId)
                .eq(ReferenceDownloadTask::getDeleted, 0L)
                .in(ReferenceDownloadTask::getTaskStatus, ACTIVE_TASK_STATUSES)
                .orderByDesc(ReferenceDownloadTask::getId)
                .last("LIMIT 1"));
        return tasks == null || tasks.isEmpty() ? null : tasks.get(0);
    }

    private ReferenceDownloadTask requireTask(Long projectId, Long corePaperId, Long taskId) {
        ReferenceDownloadTask task = taskMapper.selectOne(new LambdaQueryWrapper<ReferenceDownloadTask>()
                .eq(ReferenceDownloadTask::getId, taskId)
                .eq(ReferenceDownloadTask::getProjectId, projectId)
                .eq(ReferenceDownloadTask::getCorePaperId, corePaperId)
                .eq(ReferenceDownloadTask::getDeleted, 0L));
        if (task == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "下载任务不存在或不属于当前论文");
        }
        return task;
    }

    private List<ReferenceDownloadTaskItem> loadItems(Long taskId) {
        List<ReferenceDownloadTaskItem> items = itemMapper.selectList(new LambdaQueryWrapper<ReferenceDownloadTaskItem>()
                .eq(ReferenceDownloadTaskItem::getTaskId, taskId)
                .eq(ReferenceDownloadTaskItem::getDeleted, 0L)
                .orderByAsc(ReferenceDownloadTaskItem::getId));
        return items == null ? List.of() : items;
    }

    private void cleanupFailedCreation(Long taskId) {
        if (taskId == null) {
            return;
        }
        try {
            itemMapper.delete(new LambdaQueryWrapper<ReferenceDownloadTaskItem>()
                    .eq(ReferenceDownloadTaskItem::getTaskId, taskId));
            taskMapper.deleteById(taskId);
        } catch (RuntimeException ex) {
            log.warn("清理创建失败的批量下载任务异常 taskId={} error={}", taskId, safeMessage(ex));
        }
    }

    private ReferenceDownloadTaskResponse toResponse(ReferenceDownloadTask task,
                                                     List<ReferenceDownloadTaskItem> items) {
        List<ReferenceDownloadTaskItem> safeItems = items == null ? List.of() : items;
        Map<Long, ReferencePaper> referenceMap = loadReferenceMap(safeItems);
        List<ReferenceDownloadTaskItemResponse> itemResponses = new ArrayList<>();
        for (ReferenceDownloadTaskItem item : safeItems) {
            ReferencePaper reference = referenceMap.get(item.getReferencePaperId());
            itemResponses.add(new ReferenceDownloadTaskItemResponse(
                    item.getId(), item.getTaskId(), item.getReferencePaperId(),
                    reference == null ? null : reference.getReferenceIndex(),
                    reference == null ? null : reference.getTitle(),
                    item.getStatus(),
                    item.getRetryCount() == null ? 0 : item.getRetryCount(),
                    item.getSourceUrl(), item.getFailureReason(),
                    item.getStartedAt(), item.getCompletedAt()));
        }
        int total = task.getTotalCount() == null ? 0 : task.getTotalCount();
        int success = task.getSuccessCount() == null ? 0 : task.getSuccessCount();
        int failed = task.getFailedCount() == null ? 0 : task.getFailedCount();
        int pending = task.getPendingCount() == null ? 0 : task.getPendingCount();
        return new ReferenceDownloadTaskResponse(
                task.getId(), task.getProjectId(), task.getCorePaperId(),
                total, success, failed, pending, progress(task, total, success, failed),
                task.getTaskStatus(), task.getErrorMessage(),
                task.getCreatedAt(), task.getStartedAt(), task.getCompletedAt(), itemResponses);
    }

    private Map<Long, ReferencePaper> loadReferenceMap(List<ReferenceDownloadTaskItem> items) {
        List<Long> ids = items.stream()
                .map(ReferenceDownloadTaskItem::getReferencePaperId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (ids.isEmpty()) {
            return Map.of();
        }
        List<ReferencePaper> references = referencePaperMapper.selectList(new LambdaQueryWrapper<ReferencePaper>()
                .in(ReferencePaper::getId, ids));
        Map<Long, ReferencePaper> map = new HashMap<>();
        if (references != null) {
            for (ReferencePaper reference : references) {
                map.put(reference.getId(), reference);
            }
        }
        return map;
    }

    private int progress(ReferenceDownloadTask task, int total, int success, int failed) {
        String status = task.getTaskStatus();
        if (TASK_STATUS_COMPLETED.equals(status) || TASK_STATUS_FAILED.equals(status)) {
            return 100;
        }
        if (total <= 0) {
            return 0;
        }
        int percent = (int) Math.round((success + failed) * 100.0 / total);
        return Math.max(0, Math.min(99, percent));
    }

    private String truncate(String value, int maxChars) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        return trimmed.length() > maxChars ? trimmed.substring(0, maxChars) : trimmed;
    }

    private String safeMessage(Throwable throwable) {
        if (throwable == null) {
            return "未知错误";
        }
        String message = throwable.getMessage();
        return message == null || message.isBlank() ? throwable.getClass().getSimpleName() : message;
    }

    private record ItemResult(String status, String sourceUrl, String failureReason) {
    }
}
