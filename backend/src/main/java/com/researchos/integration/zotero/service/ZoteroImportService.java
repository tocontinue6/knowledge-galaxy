package com.researchos.integration.zotero.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.researchos.audit.AuditService;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.common.util.JsonUtils;
import com.researchos.integration.zotero.config.ZoteroProperties;
import com.researchos.integration.zotero.dto.ZoteroImportJobDetailResponse;
import com.researchos.integration.zotero.dto.ZoteroImportJobItemResponse;
import com.researchos.integration.zotero.dto.ZoteroImportJobResponse;
import com.researchos.integration.zotero.dto.ZoteroImportRequest;
import com.researchos.integration.zotero.dto.ZoteroImportStartResponse;
import com.researchos.integration.zotero.entity.UserIntegration;
import com.researchos.integration.zotero.entity.ZoteroImportItem;
import com.researchos.integration.zotero.entity.ZoteroImportJob;
import com.researchos.integration.zotero.mapper.ZoteroImportItemMapper;
import com.researchos.integration.zotero.mapper.ZoteroImportJobMapper;
import com.researchos.integration.zotero.provider.ZoteroConnectionContext;
import com.researchos.integration.zotero.provider.ZoteroProvider;
import com.researchos.project.ProjectAccessGuard;
import com.researchos.task.TaskRecord;
import com.researchos.task.TaskService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Zotero 导入编排：创建批次（复用 biz_task）、异步执行、进度/结果查询、取消与失败重试。
 * 元数据映射、PDF 下载与解析触发由 {@link ZoteroImportItemProcessor} 在单条事务内完成。
 */
@Service
public class ZoteroImportService {

    private static final Logger log = LoggerFactory.getLogger(ZoteroImportService.class);
    private static final String SCOPE_ALL = "ALL";
    private static final String SCOPE_COLLECTION = "COLLECTION";
    private static final String SCOPE_COLLECTIONS = "COLLECTIONS";
    private static final String SCOPE_ITEMS = "ITEMS";
    private static final Set<String> SCOPES = Set.of(SCOPE_ALL, SCOPE_COLLECTION, SCOPE_COLLECTIONS, SCOPE_ITEMS);
    private static final Set<String> ACTIVE_JOB_STATUS = Set.of("PENDING", "RUNNING");
    private static final int FETCH_PAGE_SIZE = 100;
    private static final int MAX_FETCH_PAGES = 20;
    private static final int MAX_DETAIL_PAGE_SIZE = 100;

    private final ZoteroImportJobMapper jobMapper;
    private final ZoteroImportItemMapper itemMapper;
    private final ZoteroConnectionService connectionService;
    private final ZoteroProvider provider;
    private final ZoteroImportItemProcessor processor;
    private final ProjectAccessGuard accessGuard;
    private final TaskService taskService;
    private final AuditService auditService;
    private final ZoteroProperties properties;

    public ZoteroImportService(ZoteroImportJobMapper jobMapper,
                               ZoteroImportItemMapper itemMapper,
                               ZoteroConnectionService connectionService,
                               ZoteroProvider provider,
                               ZoteroImportItemProcessor processor,
                               ProjectAccessGuard accessGuard,
                               TaskService taskService,
                               AuditService auditService,
                               ZoteroProperties properties) {
        this.jobMapper = jobMapper;
        this.itemMapper = itemMapper;
        this.connectionService = connectionService;
        this.provider = provider;
        this.processor = processor;
        this.accessGuard = accessGuard;
        this.taskService = taskService;
        this.auditService = auditService;
        this.properties = properties;
    }

    /** 创建导入批次并投递异步任务；同一项目同一时间仅允许一个进行中的导入 */
    @Transactional(rollbackFor = Exception.class)
    public ZoteroImportStartResponse start(Long userId, Long projectId, String roleCode,
                                           ZoteroImportRequest request) {
        accessGuard.require(projectId, userId, roleCode);
        UserIntegration connection = connectionService.requireActiveConnection(userId, request.integrationId());
        String libraryType = connectionService.normalizeLibraryType(request.libraryType());
        String libraryId = connectionService.normalizeLibraryId(connection, libraryType, request.libraryId());
        String scopeType = normalizeScopeType(request.scopeType());
        if (SCOPE_COLLECTION.equals(scopeType)
                && (request.collectionKey() == null || request.collectionKey().isBlank())) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "按分类导入时必须指定 collectionKey");
        }
        List<String> collectionKeys = normalizeCollectionKeys(request.collectionKeys());
        if (SCOPE_COLLECTIONS.equals(scopeType) && collectionKeys.isEmpty()) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "按多个分类同步时必须至少选择一个文件夹");
        }
        if (SCOPE_ITEMS.equals(scopeType)
                && (request.itemKeys() == null || request.itemKeys().isEmpty())) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "按条目导入时必须至少选择一个条目");
        }
        Long active = jobMapper.selectCount(new LambdaQueryWrapper<ZoteroImportJob>()
                .eq(ZoteroImportJob::getProjectId, projectId)
                .eq(ZoteroImportJob::getUserId, userId)
                .eq(ZoteroImportJob::getDeleted, 0L)
                .in(ZoteroImportJob::getStatus, ACTIVE_JOB_STATUS));
        if (active != null && active > 0) {
            throw new BusinessException(ResultCode.ZOTERO_IMPORT_RUNNING,
                    "当前项目已有进行中的 Zotero 导入任务，请等待完成或取消后再试");
        }
        Map<String, Object> scope = new LinkedHashMap<>();
        if (request.collectionKey() != null && !request.collectionKey().isBlank()) {
            scope.put("collectionKey", request.collectionKey().trim());
        }
        if (!collectionKeys.isEmpty()) {
            scope.put("collectionKeys", collectionKeys);
        }
        scope.put("itemKeys", request.itemKeys() == null ? List.of() : request.itemKeys());
        scope.put("includeAnnotations", request.includeAnnotations() == null || request.includeAnnotations());
        scope.put("refreshMetadata", Boolean.TRUE.equals(request.refreshMetadata()));
        scope.put("allowDuplicates", Boolean.TRUE.equals(request.allowDuplicates()));

        ZoteroImportJob job = new ZoteroImportJob();
        job.setUserId(userId);
        job.setProjectId(projectId);
        job.setIntegrationId(connection.getId());
        job.setLibraryType(libraryType);
        job.setLibraryId(libraryId);
        job.setScopeType(scopeType);
        job.setScopeJson(JsonUtils.toJson(scope));
        job.setStatus("PENDING");
        job.setStage("METADATA");
        job.setTotalItems(0);
        job.setProcessedItems(0);
        job.setSuccessCount(0);
        job.setSkippedCount(0);
        job.setFailedCount(0);
        job.setCreatedBy(userId);
        job.setUpdatedBy(userId);
        jobMapper.insert(job);

        TaskRecord task = taskService.createZoteroImportTask(projectId, userId, job.getId());
        jobMapper.update(null, new LambdaUpdateWrapper<ZoteroImportJob>()
                .eq(ZoteroImportJob::getId, job.getId())
                .set(ZoteroImportJob::getTaskId, task.getId()));
        auditService.record(userId, "ZOTERO_IMPORT_START", "PROJECT", projectId,
                Map.of("jobId", job.getId(), "scopeType", scopeType, "libraryType", libraryType));
        log.info("Zotero 导入批次已创建 jobId={} taskId={} projectId={} scope={}",
                job.getId(), task.getId(), projectId, scopeType);
        return new ZoteroImportStartResponse(job.getId(), task.getId());
    }

    public List<ZoteroImportJobResponse> listJobs(Long userId, Long projectId, String roleCode) {
        accessGuard.require(projectId, userId, roleCode);
        return jobMapper.selectList(new LambdaQueryWrapper<ZoteroImportJob>()
                        .eq(ZoteroImportJob::getProjectId, projectId)
                        .eq(ZoteroImportJob::getUserId, userId)
                        .eq(ZoteroImportJob::getDeleted, 0L)
                        .orderByDesc(ZoteroImportJob::getId)
                        .last("LIMIT 20"))
                .stream().map(this::toResponse).toList();
    }

    public ZoteroImportJobDetailResponse jobDetail(Long userId, Long jobId, Integer page, Integer pageSize) {
        ZoteroImportJob job = requireOwned(userId, jobId);
        int safePage = page == null || page < 1 ? 1 : page;
        int safeSize = pageSize == null || pageSize < 1 ? 20 : Math.min(pageSize, MAX_DETAIL_PAGE_SIZE);
        Page<ZoteroImportItem> itemPage = itemMapper.selectPage(new Page<>(safePage, safeSize),
                new LambdaQueryWrapper<ZoteroImportItem>()
                        .eq(ZoteroImportItem::getJobId, jobId)
                        .eq(ZoteroImportItem::getDeleted, 0L)
                        .orderByAsc(ZoteroImportItem::getId));
        List<ZoteroImportJobItemResponse> items = itemPage.getRecords().stream()
                .map(this::toItemResponse).toList();
        return new ZoteroImportJobDetailResponse(toResponse(job), items, itemPage.getTotal(), safePage, safeSize);
    }

    @Transactional(rollbackFor = Exception.class)
    public ZoteroImportJobResponse cancel(Long userId, Long jobId) {
        ZoteroImportJob job = requireOwned(userId, jobId);
        if (!ACTIVE_JOB_STATUS.contains(job.getStatus())) {
            throw new BusinessException(ResultCode.STATE_CONFLICT, "任务已结束，无法取消");
        }
        jobMapper.update(null, new LambdaUpdateWrapper<ZoteroImportJob>()
                .eq(ZoteroImportJob::getId, jobId)
                .set(ZoteroImportJob::getStatus, "CANCELLED")
                .set(ZoteroImportJob::getFinishedAt, LocalDateTime.now())
                .set(ZoteroImportJob::getUpdatedBy, userId));
        if (job.getTaskId() != null) {
            try {
                taskService.cancel(job.getTaskId(), userId);
            } catch (BusinessException ignored) {
                // 任务可能已结束，忽略取消失败
            }
        }
        auditService.record(userId, "ZOTERO_IMPORT_CANCEL", "PROJECT", job.getProjectId(),
                Map.of("jobId", jobId));
        return toResponse(jobMapper.selectById(jobId));
    }

    /** 仅重试失败条目：重置失败条目为 PENDING 并重新投递任务 */
    @Transactional(rollbackFor = Exception.class)
    public ZoteroImportJobResponse retryFailed(Long userId, Long jobId) {
        ZoteroImportJob job = requireOwned(userId, jobId);
        if (!"FAILED".equals(job.getStatus()) && !"PARTIAL_SUCCESS".equals(job.getStatus())) {
            throw new BusinessException(ResultCode.STATE_CONFLICT, "仅失败或部分成功的导入任务可以重试失败条目");
        }
        List<ZoteroImportItem> failedItems = itemMapper.selectList(new LambdaQueryWrapper<ZoteroImportItem>()
                .eq(ZoteroImportItem::getJobId, jobId)
                .eq(ZoteroImportItem::getStatus, "FAILED")
                .eq(ZoteroImportItem::getDeleted, 0L));
        if (failedItems.isEmpty()) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "没有失败的条目需要重试");
        }
        for (ZoteroImportItem item : failedItems) {
            itemMapper.update(null, new LambdaUpdateWrapper<ZoteroImportItem>()
                    .eq(ZoteroImportItem::getId, item.getId())
                    .set(ZoteroImportItem::getStatus, "PENDING")
                    .set(ZoteroImportItem::getErrorCode, null)
                    .set(ZoteroImportItem::getErrorMessage, null));
        }
        long success = countItems(jobId, "SUCCEEDED");
        long skipped = countItems(jobId, "SKIPPED");
        jobMapper.update(null, new LambdaUpdateWrapper<ZoteroImportJob>()
                .eq(ZoteroImportJob::getId, jobId)
                .set(ZoteroImportJob::getStatus, "PENDING")
                .set(ZoteroImportJob::getStage, "METADATA")
                .set(ZoteroImportJob::getErrorSummary, null)
                .set(ZoteroImportJob::getFinishedAt, null)
                .set(ZoteroImportJob::getProcessedItems, (int) (success + skipped))
                .set(ZoteroImportJob::getSuccessCount, (int) success)
                .set(ZoteroImportJob::getSkippedCount, (int) skipped)
                .set(ZoteroImportJob::getFailedCount, 0)
                .set(ZoteroImportJob::getUpdatedBy, userId));
        TaskRecord task = taskService.createZoteroImportTask(job.getProjectId(), userId, jobId);
        jobMapper.update(null, new LambdaUpdateWrapper<ZoteroImportJob>()
                .eq(ZoteroImportJob::getId, jobId)
                .set(ZoteroImportJob::getTaskId, task.getId()));
        auditService.record(userId, "ZOTERO_IMPORT_RETRY", "PROJECT", job.getProjectId(),
                Map.of("jobId", jobId, "retryCount", failedItems.size()));
        return toResponse(jobMapper.selectById(jobId));
    }

    /** TaskWorker 执行入口：按批次范围拉取条目并逐条导入，批次间检查取消标记 */
    public void execute(TaskRecord task) {
        Long jobId = task.getBusinessId();
        if (jobId == null) {
            taskService.markFailed(task.getId(), "导入任务缺少批次标识");
            return;
        }
        ZoteroImportJob job = jobMapper.selectById(jobId);
        if (job == null || (job.getDeleted() != null && job.getDeleted() != 0L)) {
            taskService.markFailed(task.getId(), "导入批次不存在或已删除");
            return;
        }
        if ("CANCELLED".equals(job.getStatus())) {
            return;
        }
        jobMapper.update(null, new LambdaUpdateWrapper<ZoteroImportJob>()
                .eq(ZoteroImportJob::getId, jobId)
                .set(ZoteroImportJob::getStatus, "RUNNING")
                .set(ZoteroImportJob::getTaskId, task.getId())
                .set(ZoteroImportJob::getStartedAt,
                        job.getStartedAt() == null ? LocalDateTime.now() : job.getStartedAt())
                .set(ZoteroImportJob::getUpdatedBy, job.getUserId()));
        job = jobMapper.selectById(jobId);

        final Long userId = job.getUserId();
        final Long projectId = job.getProjectId();
        final Long integrationId = job.getIntegrationId();
        final String libraryType = job.getLibraryType();
        final String libraryId = job.getLibraryId();
        final String scopeType = job.getScopeType();
        final Map<String, Object> scope = parseScope(job.getScopeJson());
        final boolean refreshMetadata = Boolean.TRUE.equals(scope.get("refreshMetadata"));
        final boolean allowDuplicates = Boolean.TRUE.equals(scope.get("allowDuplicates"));
        final boolean includeAnnotations = !Boolean.FALSE.equals(scope.get("includeAnnotations"));
        final List<String> itemKeys = toStringList(scope.get("itemKeys"));
        final String collectionKey = scope.get("collectionKey") == null
                ? null : String.valueOf(scope.get("collectionKey"));
        final List<String> collectionKeys = toStringList(scope.get("collectionKeys"));

        ZoteroConnectionContext context;
        try {
            UserIntegration connection = connectionService.requireActiveConnection(userId, integrationId);
            context = connectionService.contextOf(connection);
        } catch (RuntimeException ex) {
            failJob(job, task, messageOf(ex));
            return;
        }

        int processed = job.getProcessedItems() == null ? 0 : job.getProcessedItems();
        int success = job.getSuccessCount() == null ? 0 : job.getSuccessCount();
        int skipped = job.getSkippedCount() == null ? 0 : job.getSkippedCount();
        int failed = job.getFailedCount() == null ? 0 : job.getFailedCount();
        int total = job.getTotalItems() == null ? 0 : job.getTotalItems();
        try {
            List<ZoteroImportItem> existingItems = itemMapper.selectList(new LambdaQueryWrapper<ZoteroImportItem>()
                    .eq(ZoteroImportItem::getJobId, jobId)
                    .eq(ZoteroImportItem::getDeleted, 0L)
                    .orderByAsc(ZoteroImportItem::getId));
            boolean retryMode = !existingItems.isEmpty();
            List<WorkItem> workItems = new ArrayList<>();
            if (retryMode) {
                for (ZoteroImportItem item : existingItems) {
                    if (!"PENDING".equals(item.getStatus())) {
                        continue;
                    }
                    try {
                        ZoteroProvider.ItemSummary summary = provider.getItem(context,
                                libraryType, libraryId, item.getExternalKey()).item();
                        workItems.add(new WorkItem(item, new FetchedItem(item.getExternalKey(),
                                item.getTitle(), summary, null)));
                    } catch (RuntimeException ex) {
                        itemMapper.update(null, new LambdaUpdateWrapper<ZoteroImportItem>()
                                .eq(ZoteroImportItem::getId, item.getId())
                                .set(ZoteroImportItem::getStatus, "FAILED")
                                .set(ZoteroImportItem::getErrorCode, "ITEM_FETCH_FAILED")
                                .set(ZoteroImportItem::getErrorMessage, truncate(messageOf(ex), 300)));
                        processed++;
                        failed++;
                    }
                }
            } else {
                List<FetchedItem> fetched = collectFetched(context, libraryType, libraryId, scopeType,
                        collectionKey, collectionKeys, itemKeys);
                for (FetchedItem entry : fetched) {
                    ZoteroImportItem item = new ZoteroImportItem();
                    item.setJobId(jobId);
                    item.setExternalKey(entry.externalKey());
                    item.setItemType("ITEM");
                    item.setTitle(truncate(entry.title(), 500));
                    item.setStatus("PENDING");
                    itemMapper.insert(item);
                    workItems.add(new WorkItem(item, entry));
                }
                total = fetched.size();
                jobMapper.update(null, new LambdaUpdateWrapper<ZoteroImportJob>()
                        .eq(ZoteroImportJob::getId, jobId)
                        .set(ZoteroImportJob::getTotalItems, total));
            }

            ZoteroImportItemProcessor.ImportContext ctx = new ZoteroImportItemProcessor.ImportContext(
                    jobId, userId, projectId, integrationId, libraryType, libraryId,
                    context, refreshMetadata, allowDuplicates, includeAnnotations, retryMode);
            for (WorkItem work : workItems) {
                if (isCancelled(jobId)) {
                    finishCancelled(jobId, task);
                    return;
                }
                ZoteroImportItemProcessor.Outcome outcome;
                if (work.fetched().summary() == null) {
                    outcome = new ZoteroImportItemProcessor.Outcome("FAILED", "ITEM_FETCH_FAILED",
                            truncate(work.fetched().errorMessage(), 300), null);
                } else {
                    try {
                        outcome = processor.importItem(ctx, work.fetched().summary());
                    } catch (RuntimeException ex) {
                        log.warn("Zotero 导入条目异常 jobId={} itemKey={} cause={}",
                                jobId, work.fetched().summary().key(), ex.getClass().getSimpleName());
                        outcome = new ZoteroImportItemProcessor.Outcome("FAILED", "IMPORT_FAILED",
                                truncate(messageOf(ex), 300), null);
                    }
                }
                updateItemOutcome(work.item(), outcome);
                processed++;
                if ("SUCCEEDED".equals(outcome.status())) {
                    success++;
                } else if ("SKIPPED".equals(outcome.status())) {
                    skipped++;
                } else {
                    failed++;
                }
                jobMapper.update(null, new LambdaUpdateWrapper<ZoteroImportJob>()
                        .eq(ZoteroImportJob::getId, jobId)
                        .set(ZoteroImportJob::getProcessedItems, processed)
                        .set(ZoteroImportJob::getSuccessCount, success)
                        .set(ZoteroImportJob::getSkippedCount, skipped)
                        .set(ZoteroImportJob::getFailedCount, failed)
                        .set(ZoteroImportJob::getTotalItems, total)
                        .set(ZoteroImportJob::getStage, "ATTACHMENT"));
                int progress = total <= 0 ? 90
                        : Math.min(95, 10 + (int) Math.round(processed * 85.0 / total));
                taskService.updateProgress(task.getId(), progress);
            }
            finishJob(jobId, task, total, processed, success, skipped, failed);
        } catch (RuntimeException ex) {
            log.warn("Zotero 导入执行异常 jobId={} cause={}", jobId, ex.getClass().getSimpleName());
            failJob(jobMapper.selectById(jobId), task, messageOf(ex));
        }
    }

    /** 按范围拉取条目：ALL / COLLECTION / COLLECTIONS 分页循环（单集合上限 20 页），ITEMS 逐条获取并记录失败 */
    private List<FetchedItem> collectFetched(ZoteroConnectionContext context, String libraryType,
                                             String libraryId, String scopeType, String collectionKey,
                                             List<String> collectionKeys, List<String> itemKeys) {
        List<FetchedItem> result = new ArrayList<>();
        if (SCOPE_ITEMS.equals(scopeType)) {
            for (String key : itemKeys) {
                try {
                    ZoteroProvider.ItemSummary summary = provider.getItem(context, libraryType, libraryId, key).item();
                    result.add(new FetchedItem(key, summary.title(), summary, null));
                } catch (RuntimeException ex) {
                    result.add(new FetchedItem(key, key, null, messageOf(ex)));
                }
            }
            return result;
        }
        // 多文件夹按条目 key 去重，保持文件夹顺序与库内顺序，避免同一文献跨文件夹重复导入
        Map<String, FetchedItem> unique = new LinkedHashMap<>();
        if (SCOPE_COLLECTIONS.equals(scopeType)) {
            for (String key : collectionKeys) {
                for (FetchedItem item : fetchCollectionItems(context, libraryType, libraryId, key)) {
                    unique.putIfAbsent(item.externalKey(), item);
                }
            }
        } else {
            String effectiveCollection = SCOPE_COLLECTION.equals(scopeType) ? collectionKey : null;
            for (FetchedItem item : fetchCollectionItems(context, libraryType, libraryId, effectiveCollection)) {
                unique.putIfAbsent(item.externalKey(), item);
            }
        }
        return new ArrayList<>(unique.values());
    }

    /** 分页拉取单个文献库或文件夹下的顶层条目（上限 20 页） */
    private List<FetchedItem> fetchCollectionItems(ZoteroConnectionContext context, String libraryType,
                                                   String libraryId, String collectionKey) {
        List<FetchedItem> result = new ArrayList<>();
        int remoteTotal = -1;
        for (int page = 1; page <= MAX_FETCH_PAGES; page++) {
            ZoteroProvider.ItemPage pageData = provider.getItems(context, libraryType, libraryId,
                    collectionKey, page, FETCH_PAGE_SIZE);
            if (page == 1) {
                remoteTotal = pageData.total();
            }
            if (pageData.items().isEmpty()) {
                break;
            }
            for (ZoteroProvider.ItemSummary summary : pageData.items()) {
                result.add(new FetchedItem(summary.key(), summary.title(), summary, null));
            }
            if (remoteTotal >= 0 && result.size() >= remoteTotal) {
                break;
            }
            if (pageData.items().size() < FETCH_PAGE_SIZE) {
                break;
            }
        }
        return result;
    }

    /** 多文件夹标识归一化：去空、校验格式、去重保序 */
    private List<String> normalizeCollectionKeys(List<String> rawKeys) {
        if (rawKeys == null || rawKeys.isEmpty()) {
            return List.of();
        }
        LinkedHashSet<String> keys = new LinkedHashSet<>();
        for (String raw : rawKeys) {
            if (raw == null || raw.isBlank()) {
                continue;
            }
            String key = raw.trim();
            if (!key.matches("[A-Za-z0-9_-]{1,64}")) {
                throw new BusinessException(ResultCode.PARAM_INVALID, "Collection 标识不合法");
            }
            keys.add(key);
        }
        return new ArrayList<>(keys);
    }

    private void finishJob(Long jobId, TaskRecord task, int total, int processed,
                           int success, int skipped, int failed) {
        String status;
        if (failed == 0) {
            status = "SUCCEEDED";
        } else if (success + skipped > 0) {
            status = "PARTIAL_SUCCESS";
        } else {
            status = "FAILED";
        }
        String errorSummary = failed > 0 ? buildErrorSummary(jobId) : null;
        jobMapper.update(null, new LambdaUpdateWrapper<ZoteroImportJob>()
                .eq(ZoteroImportJob::getId, jobId)
                .set(ZoteroImportJob::getStatus, status)
                .set(ZoteroImportJob::getStage, "DONE")
                .set(ZoteroImportJob::getTotalItems, total)
                .set(ZoteroImportJob::getProcessedItems, processed)
                .set(ZoteroImportJob::getSuccessCount, success)
                .set(ZoteroImportJob::getSkippedCount, skipped)
                .set(ZoteroImportJob::getFailedCount, failed)
                .set(ZoteroImportJob::getErrorSummary, errorSummary)
                .set(ZoteroImportJob::getFinishedAt, LocalDateTime.now()));
        if ("FAILED".equals(status)) {
            taskService.markFailed(task.getId(), errorSummary == null ? "Zotero 导入失败" : errorSummary);
        } else {
            taskService.markCompleted(task.getId(), 100);
        }
        log.info("Zotero 导入完成 jobId={} status={} total={} success={} skipped={} failed={}",
                jobId, status, total, success, skipped, failed);
    }

    private void failJob(ZoteroImportJob job, TaskRecord task, String message) {
        String summary = truncate(message == null || message.isBlank() ? "Zotero 导入失败" : message, 500);
        if (job != null) {
            jobMapper.update(null, new LambdaUpdateWrapper<ZoteroImportJob>()
                    .eq(ZoteroImportJob::getId, job.getId())
                    .set(ZoteroImportJob::getStatus, "FAILED")
                    .set(ZoteroImportJob::getStage, "DONE")
                    .set(ZoteroImportJob::getErrorSummary, summary)
                    .set(ZoteroImportJob::getFinishedAt, LocalDateTime.now()));
        }
        taskService.markFailed(task.getId(), summary);
    }

    private void finishCancelled(Long jobId, TaskRecord task) {
        jobMapper.update(null, new LambdaUpdateWrapper<ZoteroImportJob>()
                .eq(ZoteroImportJob::getId, jobId)
                .set(ZoteroImportJob::getStatus, "CANCELLED")
                .set(ZoteroImportJob::getFinishedAt, LocalDateTime.now()));
        try {
            taskService.cancel(task.getId(), task.getUserId());
        } catch (BusinessException ignored) {
            // 任务可能已终态，忽略
        }
    }

    private boolean isCancelled(Long jobId) {
        ZoteroImportJob current = jobMapper.selectById(jobId);
        return current != null && "CANCELLED".equals(current.getStatus());
    }

    private void updateItemOutcome(ZoteroImportItem item, ZoteroImportItemProcessor.Outcome outcome) {
        itemMapper.update(null, new LambdaUpdateWrapper<ZoteroImportItem>()
                .eq(ZoteroImportItem::getId, item.getId())
                .set(ZoteroImportItem::getStatus, outcome.status())
                .set(ZoteroImportItem::getErrorCode, outcome.errorCode())
                .set(ZoteroImportItem::getErrorMessage, truncate(outcome.errorMessage(), 500))
                .set(ZoteroImportItem::getPaperId, outcome.paperId()));
    }

    private String buildErrorSummary(Long jobId) {
        List<ZoteroImportItem> failedItems = itemMapper.selectList(new LambdaQueryWrapper<ZoteroImportItem>()
                .eq(ZoteroImportItem::getJobId, jobId)
                .eq(ZoteroImportItem::getStatus, "FAILED")
                .eq(ZoteroImportItem::getDeleted, 0L)
                .orderByAsc(ZoteroImportItem::getId)
                .last("LIMIT 3"));
        StringBuilder builder = new StringBuilder();
        for (ZoteroImportItem item : failedItems) {
            if (builder.length() > 0) {
                builder.append("；");
            }
            String title = item.getTitle() == null ? item.getExternalKey() : item.getTitle();
            String message = item.getErrorMessage() == null ? "导入失败" : item.getErrorMessage();
            builder.append(title).append("：").append(message);
        }
        return truncate(builder.length() == 0 ? "部分条目导入失败" : builder.toString(), 480);
    }

    private long countItems(Long jobId, String status) {
        Long count = itemMapper.selectCount(new LambdaQueryWrapper<ZoteroImportItem>()
                .eq(ZoteroImportItem::getJobId, jobId)
                .eq(ZoteroImportItem::getStatus, status)
                .eq(ZoteroImportItem::getDeleted, 0L));
        return count == null ? 0L : count;
    }

    private ZoteroImportJob requireOwned(Long userId, Long jobId) {
        ZoteroImportJob job = jobMapper.selectById(jobId);
        if (job == null || (job.getDeleted() != null && job.getDeleted() != 0L)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "导入批次不存在");
        }
        if (!job.getUserId().equals(userId)) {
            throw new BusinessException(ResultCode.FORBIDDEN, "无权访问该导入批次");
        }
        return job;
    }

    private String normalizeScopeType(String scopeType) {
        if (scopeType == null || scopeType.isBlank()) {
            return SCOPE_ALL;
        }
        String upper = scopeType.trim().toUpperCase();
        if (!SCOPES.contains(upper)) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "不支持的导入范围：" + scopeType);
        }
        return upper;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parseScope(String scopeJson) {
        if (scopeJson == null || scopeJson.isBlank()) {
            return Map.of();
        }
        Object parsed = JsonUtils.fromJson(scopeJson, Object.class);
        return parsed instanceof Map<?, ?> map ? (Map<String, Object>) map : Map.of();
    }

    private List<String> toStringList(Object value) {
        if (!(value instanceof List<?> list)) {
            return List.of();
        }
        List<String> result = new ArrayList<>();
        for (Object item : list) {
            if (item != null && !String.valueOf(item).isBlank()) {
                result.add(String.valueOf(item));
            }
        }
        return result;
    }

    private static String messageOf(Throwable ex) {
        if (ex == null) {
            return "未知错误";
        }
        String message = ex.getMessage();
        return message == null || message.isBlank() ? ex.getClass().getSimpleName() : message;
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() > max ? value.substring(0, max) : value;
    }

    private ZoteroImportJobResponse toResponse(ZoteroImportJob job) {
        return new ZoteroImportJobResponse(job.getId(), job.getProjectId(), job.getIntegrationId(),
                job.getTaskId(), job.getLibraryType(), job.getLibraryId(), job.getScopeType(),
                job.getStatus(), job.getStage(),
                job.getTotalItems() == null ? 0 : job.getTotalItems(),
                job.getProcessedItems() == null ? 0 : job.getProcessedItems(),
                job.getSuccessCount() == null ? 0 : job.getSuccessCount(),
                job.getSkippedCount() == null ? 0 : job.getSkippedCount(),
                job.getFailedCount() == null ? 0 : job.getFailedCount(),
                job.getErrorSummary(), job.getStartedAt(), job.getFinishedAt(), job.getCreatedAt());
    }

    private ZoteroImportJobItemResponse toItemResponse(ZoteroImportItem item) {
        return new ZoteroImportJobItemResponse(item.getId(), item.getExternalKey(), item.getItemType(),
                item.getTitle(), item.getStatus(), item.getErrorCode(), item.getErrorMessage(),
                item.getPaperId());
    }

    private record FetchedItem(String externalKey, String title, ZoteroProvider.ItemSummary summary,
                               String errorMessage) {
    }

    private record WorkItem(ZoteroImportItem item, FetchedItem fetched) {
    }
}
