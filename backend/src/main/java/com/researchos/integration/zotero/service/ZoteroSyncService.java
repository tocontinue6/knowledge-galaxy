package com.researchos.integration.zotero.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.researchos.audit.AuditService;
import com.researchos.integration.zotero.dto.ZoteroSyncStartResponse;
import com.researchos.integration.zotero.entity.ExternalResourceMapping;
import com.researchos.integration.zotero.entity.UserIntegration;
import com.researchos.integration.zotero.entity.ZoteroSyncCheckpoint;
import com.researchos.integration.zotero.mapper.ExternalResourceMappingMapper;
import com.researchos.integration.zotero.mapper.ZoteroSyncCheckpointMapper;
import com.researchos.integration.zotero.provider.ZoteroConnectionContext;
import com.researchos.integration.zotero.provider.ZoteroProvider;
import com.researchos.task.TaskRecord;
import com.researchos.task.TaskService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 手动增量同步：读取连接游标 → 增量拉取个人库变更条目 → 仅刷新已映射条目并补导入新增批注；
 * 未映射的新增条目不自动导入；全部成功才推进游标，失败不推进并记录连接同步状态。
 */
@Service
public class ZoteroSyncService {

    private static final Logger log = LoggerFactory.getLogger(ZoteroSyncService.class);
    private static final String PROVIDER = "ZOTERO";
    private static final String LIBRARY_USER = "USER";
    private static final String INTERNAL_PAPER = "PAPER";

    private final ZoteroConnectionService connectionService;
    private final ZoteroProvider provider;
    private final ZoteroImportItemProcessor processor;
    private final ZoteroSyncCheckpointMapper checkpointMapper;
    private final ExternalResourceMappingMapper mappingMapper;
    private final TaskService taskService;
    private final AuditService auditService;

    public ZoteroSyncService(ZoteroConnectionService connectionService,
                             ZoteroProvider provider,
                             ZoteroImportItemProcessor processor,
                             ZoteroSyncCheckpointMapper checkpointMapper,
                             ExternalResourceMappingMapper mappingMapper,
                             TaskService taskService,
                             AuditService auditService) {
        this.connectionService = connectionService;
        this.provider = provider;
        this.processor = processor;
        this.checkpointMapper = checkpointMapper;
        this.mappingMapper = mappingMapper;
        this.taskService = taskService;
        this.auditService = auditService;
    }

    /** 发起手动同步：校验连接归属与状态，创建或复用进行中的同步任务 */
    public ZoteroSyncStartResponse start(Long userId, Long integrationId) {
        connectionService.requireActiveConnection(userId, integrationId);
        TaskRecord task = taskService.createZoteroSyncTask(userId, integrationId);
        auditService.record(userId, "ZOTERO_SYNC_START", "USER_INTEGRATION", integrationId,
                Map.of("taskId", task.getId()));
        return new ZoteroSyncStartResponse(task.getId());
    }

    /** TaskWorker 执行入口：businessId = 连接 ID */
    public void execute(TaskRecord task) {
        Long integrationId = task.getBusinessId();
        if (integrationId == null) {
            taskService.markFailed(task.getId(), "同步任务缺少连接标识");
            return;
        }
        Long userId = task.getUserId();
        try {
            UserIntegration connection = connectionService.requireActiveConnection(userId, integrationId);
            ZoteroConnectionContext context = connectionService.contextOf(connection);
            connectionService.updateSyncState(integrationId, "RUNNING", null);
            String libraryType = LIBRARY_USER;
            String libraryId = connection.getExternalUserId();
            ZoteroSyncCheckpoint checkpoint = findCheckpoint(integrationId, libraryType, libraryId);
            long sinceVersion = checkpoint == null || checkpoint.getLibraryVersion() == null
                    ? 0L : checkpoint.getLibraryVersion();
            ZoteroProvider.ChangedItems changed = provider.fetchChangedItems(
                    context, libraryType, libraryId, sinceVersion);
            ZoteroImportItemProcessor.ImportContext ctx = new ZoteroImportItemProcessor.ImportContext(
                    0L, userId, 0L, integrationId, libraryType, libraryId,
                    context, true, true, true, false);
            int refreshed = 0;
            int skipped = 0;
            int failed = 0;
            for (ZoteroProvider.ItemSummary summary : changed.items()) {
                ExternalResourceMapping mapping = findPaperMapping(userId, integrationId,
                        libraryType, libraryId, summary.key());
                if (mapping == null) {
                    // 新增但未导入过的条目：手动同步不自动导入，交由用户在导入中心选择
                    skipped++;
                    continue;
                }
                String error = processor.refreshMapped(ctx, summary);
                if (error != null) {
                    failed++;
                    log.warn("Zotero 同步条目失败 integrationId={} itemKey={} cause={}",
                            integrationId, summary.key(), error);
                } else {
                    refreshed++;
                }
            }
            // 连接级同步只刷新已导入条目；未映射的新增条目需在项目内选择资料库/文件夹后同步导入
            String message = skipped > 0
                    ? String.format("同步完成：刷新 %d 条，失败 %d 条；另有 %d 条未导入资源，请在项目中点击「同步资料库」选择导入",
                            refreshed, failed, skipped)
                    : String.format("同步完成：刷新 %d 条，失败 %d 条", refreshed, failed);
            if (failed > 0) {
                // 存在失败条目：不推进游标，下次同步重试
                connectionService.updateSyncState(integrationId, "FAILED", truncate(message, 480));
                taskService.markFailed(task.getId(), message);
            } else {
                saveCheckpoint(integrationId, libraryType, libraryId, changed.latestVersion());
                connectionService.updateSyncState(integrationId, "SYNCED", message);
                taskService.markCompleted(task.getId(), 100);
            }
            log.info("Zotero 同步完成 integrationId={} since={} latest={} refreshed={} skipped={} failed={}",
                    integrationId, sinceVersion, changed.latestVersion(), refreshed, skipped, failed);
        } catch (RuntimeException ex) {
            String message = ex.getMessage() == null || ex.getMessage().isBlank()
                    ? "Zotero 同步失败" : ex.getMessage();
            log.warn("Zotero 同步执行异常 integrationId={} cause={}", integrationId,
                    ex.getClass().getSimpleName());
            connectionService.updateSyncState(integrationId, "FAILED", truncate(message, 480));
            taskService.markFailed(task.getId(), message);
        }
    }

    private ExternalResourceMapping findPaperMapping(Long userId, Long integrationId, String libraryType,
                                                     String libraryId, String itemKey) {
        List<ExternalResourceMapping> rows = mappingMapper.selectList(
                new LambdaQueryWrapper<ExternalResourceMapping>()
                        .eq(ExternalResourceMapping::getUserId, userId)
                        .eq(ExternalResourceMapping::getIntegrationId, integrationId)
                        .eq(ExternalResourceMapping::getProvider, PROVIDER)
                        .eq(ExternalResourceMapping::getExternalLibraryType, libraryType)
                        .eq(ExternalResourceMapping::getExternalLibraryId, libraryId)
                        .eq(ExternalResourceMapping::getExternalKey, itemKey)
                        .eq(ExternalResourceMapping::getInternalType, INTERNAL_PAPER)
                        .eq(ExternalResourceMapping::getDeleted, 0L)
                        .last("LIMIT 1"));
        return rows.isEmpty() ? null : rows.get(0);
    }

    private ZoteroSyncCheckpoint findCheckpoint(Long integrationId, String libraryType, String libraryId) {
        List<ZoteroSyncCheckpoint> rows = checkpointMapper.selectList(
                new LambdaQueryWrapper<ZoteroSyncCheckpoint>()
                        .eq(ZoteroSyncCheckpoint::getIntegrationId, integrationId)
                        .eq(ZoteroSyncCheckpoint::getLibraryType, libraryType)
                        .eq(ZoteroSyncCheckpoint::getLibraryId, libraryId)
                        .eq(ZoteroSyncCheckpoint::getDeleted, 0L)
                        .last("LIMIT 1"));
        return rows.isEmpty() ? null : rows.get(0);
    }

    private void saveCheckpoint(Long integrationId, String libraryType, String libraryId, long version) {
        ZoteroSyncCheckpoint existing = findCheckpoint(integrationId, libraryType, libraryId);
        if (existing == null) {
            ZoteroSyncCheckpoint checkpoint = new ZoteroSyncCheckpoint();
            checkpoint.setIntegrationId(integrationId);
            checkpoint.setLibraryType(libraryType);
            checkpoint.setLibraryId(libraryId);
            checkpoint.setLibraryVersion(version);
            checkpoint.setLastSyncAt(LocalDateTime.now());
            checkpointMapper.insert(checkpoint);
            return;
        }
        ZoteroSyncCheckpoint patch = new ZoteroSyncCheckpoint();
        patch.setId(existing.getId());
        patch.setLibraryVersion(version);
        patch.setLastSyncAt(LocalDateTime.now());
        checkpointMapper.updateById(patch);
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() > max ? value.substring(0, max) : value;
    }
}
