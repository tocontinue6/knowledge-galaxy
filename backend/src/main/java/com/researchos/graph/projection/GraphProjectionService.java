package com.researchos.graph.projection;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.researchos.audit.AuditService;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.PageResult;
import com.researchos.common.result.ResultCode;
import com.researchos.common.util.JsonUtils;
import com.researchos.config.ConfigService;
import com.researchos.graph.neo4j.Neo4jClient;
import com.researchos.graph.projection.dto.GraphOutboxEventResponse;
import com.researchos.graph.projection.dto.GraphProjectionResponse;
import com.researchos.graph.projection.dto.GraphReconcileResponse;
import com.researchos.graph.projection.dto.GraphRouteLogResponse;
import com.researchos.graph.projection.mapper.GraphOutboxMapper;
import com.researchos.graph.projection.mapper.GraphProjectionMapper;
import com.researchos.graph.projection.mapper.GraphRouteLogMapper;
import com.researchos.project.Project;
import com.researchos.project.mapper.ProjectMapper;
import com.researchos.task.TaskRecord;
import com.researchos.task.TaskService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 项目图谱投影状态服务：状态查询、回填/重建触发、对账、事件重放、路由日志与紧急回退开关。
 */
@Service
public class GraphProjectionService {

    private static final Logger log = LoggerFactory.getLogger(GraphProjectionService.class);
    private static final int MAX_PAGE_SIZE = 100;
    private static final Set<String> ACTIVE_STATUS = Set.of("BACKFILLING", "REBUILDING", "CATCHING_UP");
    private static final Set<String> EVENT_STATUS = Set.of("PENDING", "PROCESSING", "SUCCEEDED", "FAILED", "DEAD");
    private static final long EMERGENCY_CACHE_MILLIS = 5000L;

    private final GraphProjectionMapper projectionMapper;
    private final GraphOutboxMapper outboxMapper;
    private final GraphRouteLogMapper routeLogMapper;
    private final ProjectMapper projectMapper;
    private final TaskService taskService;
    private final AuditService auditService;
    private final ConfigService configService;
    private final GraphReconciliationService reconciliationService;
    private final Neo4jClient neo4jClient;

    private volatile boolean emergencyCacheValue;
    private volatile long emergencyCacheUntil;

    public GraphProjectionService(GraphProjectionMapper projectionMapper,
                                  GraphOutboxMapper outboxMapper,
                                  GraphRouteLogMapper routeLogMapper,
                                  ProjectMapper projectMapper,
                                  TaskService taskService,
                                  AuditService auditService,
                                  ConfigService configService,
                                  GraphReconciliationService reconciliationService,
                                  Neo4jClient neo4jClient) {
        this.projectionMapper = projectionMapper;
        this.outboxMapper = outboxMapper;
        this.routeLogMapper = routeLogMapper;
        this.projectMapper = projectMapper;
        this.taskService = taskService;
        this.auditService = auditService;
        this.configService = configService;
        this.reconciliationService = reconciliationService;
        this.neo4jClient = neo4jClient;
    }

    public GraphProjection findRow(Long projectId) {
        List<GraphProjection> rows = projectionMapper.selectList(new LambdaQueryWrapper<GraphProjection>()
                .eq(GraphProjection::getProjectId, projectId)
                .eq(GraphProjection::getDeleted, 0L)
                .last("LIMIT 1"));
        return rows.isEmpty() ? null : rows.get(0);
    }

    public String statusOf(Long projectId) {
        GraphProjection row = findRow(projectId);
        return row == null ? GraphProjectionStatus.NOT_INITIALIZED.name() : row.getStatus();
    }

    public boolean isReady(Long projectId) {
        return GraphProjectionStatus.READY.name().equals(statusOf(projectId));
    }

    /** 全局紧急回退开关，读取缓存 5 秒 */
    public boolean isEmergencyFallbackEnabled() {
        long now = System.currentTimeMillis();
        if (now < emergencyCacheUntil) {
            return emergencyCacheValue;
        }
        boolean value = configService.graphEmergencyFallbackToMysql();
        emergencyCacheValue = value;
        emergencyCacheUntil = now + EMERGENCY_CACHE_MILLIS;
        return value;
    }

    public GraphProjectionResponse getProject(Long projectId) {
        Project project = requireProject(projectId);
        return toResponse(findRow(projectId), project);
    }

    public PageResult<GraphProjectionResponse> listProjects(String status, int pageNum, int pageSize) {
        int safePageNum = Math.max(pageNum, 1);
        int safePageSize = Math.min(Math.max(pageSize, 1), MAX_PAGE_SIZE);
        String normalized = status == null || status.isBlank() ? null : status.trim().toUpperCase();
        if (normalized != null && GraphProjectionStatus.parse(normalized) == GraphProjectionStatus.NOT_INITIALIZED
                && !GraphProjectionStatus.NOT_INITIALIZED.name().equals(normalized)) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "不支持的投影状态：" + status);
        }
        LambdaQueryWrapper<Project> wrapper = new LambdaQueryWrapper<Project>()
                .eq(Project::getDeleted, 0L)
                .orderByDesc(Project::getId);
        if (normalized != null) {
            if (GraphProjectionStatus.NOT_INITIALIZED.name().equals(normalized)) {
                List<Long> tracked = projectionMapper.selectList(new LambdaQueryWrapper<GraphProjection>()
                                .eq(GraphProjection::getDeleted, 0L))
                        .stream().map(GraphProjection::getProjectId).toList();
                if (!tracked.isEmpty()) {
                    wrapper.notIn(Project::getId, tracked);
                }
            } else {
                List<Long> projectIds = projectionMapper.selectList(new LambdaQueryWrapper<GraphProjection>()
                                .eq(GraphProjection::getDeleted, 0L)
                                .eq(GraphProjection::getStatus, normalized))
                        .stream().map(GraphProjection::getProjectId).toList();
                if (projectIds.isEmpty()) {
                    return PageResult.empty(safePageNum, safePageSize);
                }
                wrapper.in(Project::getId, projectIds);
            }
        }
        Page<Project> page = projectMapper.selectPage(new Page<>(safePageNum, safePageSize), wrapper);
        List<GraphProjectionResponse> records = page.getRecords().stream()
                .map(project -> toResponse(findRow(project.getId()), project))
                .toList();
        return new PageResult<>(records, page.getTotal(), safePageNum, safePageSize);
    }

    @Transactional(rollbackFor = Exception.class)
    public GraphProjectionResponse requestBackfill(Long projectId, Long actorId, boolean rebuild) {
        Project project = requireProject(projectId);
        if (!neo4jClient.isEnabled()) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "Neo4j 未启用，无法执行图谱投影回填");
        }
        GraphProjection existing = findRow(projectId);
        if (existing != null && ACTIVE_STATUS.contains(existing.getStatus())) {
            throw new BusinessException(ResultCode.STATE_CONFLICT, "该项目已有进行中的图谱投影任务");
        }
        TaskRecord task = taskService.createGraphBackfillTask(projectId, actorId);
        Long checkpoint = outboxMapper.maxId();
        int pending = outboxMapper.countPendingByProject(projectId);
        int dead = outboxMapper.countDeadByProject(projectId);
        String targetStatus = rebuild ? GraphProjectionStatus.REBUILDING.name()
                : GraphProjectionStatus.BACKFILLING.name();
        if (existing == null) {
            GraphProjection row = new GraphProjection();
            row.setProjectId(projectId);
            row.setStatus(targetStatus);
            row.setBackfillTaskId(task.getId());
            row.setCheckpointEventId(checkpoint);
            row.setTotalNodes(0);
            row.setProcessedNodes(0);
            row.setTotalRelations(0);
            row.setProcessedRelations(0);
            row.setPendingEvents(pending);
            row.setFailedEvents(dead);
            row.setCreatedBy(actorId);
            row.setUpdatedBy(actorId);
            row.setDeleted(0L);
            projectionMapper.insert(row);
        } else {
            projectionMapper.update(null, new LambdaUpdateWrapper<GraphProjection>()
                    .eq(GraphProjection::getId, existing.getId())
                    .set(GraphProjection::getStatus, targetStatus)
                    .set(GraphProjection::getBackfillTaskId, task.getId())
                    .set(GraphProjection::getCheckpointEventId, checkpoint)
                    .set(GraphProjection::getTotalNodes, 0)
                    .set(GraphProjection::getProcessedNodes, 0)
                    .set(GraphProjection::getTotalRelations, 0)
                    .set(GraphProjection::getProcessedRelations, 0)
                    .set(GraphProjection::getPendingEvents, pending)
                    .set(GraphProjection::getFailedEvents, dead)
                    .set(GraphProjection::getReadyAt, null)
                    .set(GraphProjection::getLastReconcileDiff, null)
                    .set(GraphProjection::getDegradedReason, null)
                    .set(GraphProjection::getErrorMessage, null)
                    .set(GraphProjection::getUpdatedBy, actorId));
        }
        String action = rebuild ? "GRAPH_PROJECTION_REBUILD" : "GRAPH_PROJECTION_BACKFILL";
        auditService.record(actorId, action, "PROJECT", projectId,
                Map.of("taskId", task.getId(), "checkpointEventId", checkpoint == null ? 0L : checkpoint));
        log.info("图谱投影{}任务已创建 projectId={} taskId={} checkpoint={}",
                rebuild ? "重建" : "回填", projectId, task.getId(), checkpoint);
        return toResponse(findRow(projectId), project);
    }

    public GraphReconcileResponse reconcile(Long projectId, Long actorId) {
        requireProject(projectId);
        GraphReconciliationService.ReconcileResult result = reconciliationService.reconcile(projectId);
        GraphReconciliationService.SelfCheckResult selfCheck = reconciliationService.selfCheck(projectId);
        LocalDateTime now = LocalDateTime.now();
        GraphProjection row = findRow(projectId);
        if (row != null) {
            projectionMapper.update(null, new LambdaUpdateWrapper<GraphProjection>()
                    .eq(GraphProjection::getId, row.getId())
                    .set(GraphProjection::getLastReconciledAt, now)
                    .set(GraphProjection::getLastReconcileDiff, result.remainingDiff())
                    .set(GraphProjection::getUpdatedBy, actorId));
            if (result.remainingDiff() > 0) {
                markDegraded(projectId, "RECONCILE_DIFF");
            }
        }
        auditService.record(actorId, "GRAPH_PROJECTION_RECONCILE", "PROJECT", projectId,
                Map.of("totalDiff", result.totalDiff(), "repaired", result.repaired(),
                        "remainingDiff", result.remainingDiff(), "selfCheckPassed", selfCheck.passed()));
        return new GraphReconcileResponse(projectId, result.totalDiff(), result.repaired(),
                result.remainingDiff(), result.nodeMissing(), result.nodeExtra(), result.nodeAttrMismatch(),
                result.relationMissing(), result.relationExtra(), result.relationAttrMismatch(),
                result.relationEndpointMismatch(), result.projectMismatch(), result.versionLag(),
                result.orphanRelations(), result.tombstoneResidual(), result.evidenceMissing(),
                selfCheck.passed());
    }

    public PageResult<GraphOutboxEventResponse> listEvents(String status, Long projectId,
                                                           int pageNum, int pageSize) {
        int safePageNum = Math.max(pageNum, 1);
        int safePageSize = Math.min(Math.max(pageSize, 1), MAX_PAGE_SIZE);
        LambdaQueryWrapper<GraphOutboxEvent> wrapper = new LambdaQueryWrapper<GraphOutboxEvent>()
                .eq(projectId != null, GraphOutboxEvent::getProjectId, projectId)
                .orderByDesc(GraphOutboxEvent::getId);
        if (status == null || status.isBlank()) {
            wrapper.in(GraphOutboxEvent::getStatus, "FAILED", "DEAD");
        } else {
            String normalized = status.trim().toUpperCase();
            if (!EVENT_STATUS.contains(normalized)) {
                throw new BusinessException(ResultCode.PARAM_INVALID, "不支持的事件状态：" + status);
            }
            wrapper.eq(GraphOutboxEvent::getStatus, normalized);
        }
        Page<GraphOutboxEvent> page = outboxMapper.selectPage(new Page<>(safePageNum, safePageSize), wrapper);
        List<GraphOutboxEventResponse> records = page.getRecords().stream().map(this::toEventResponse).toList();
        return new PageResult<>(records, page.getTotal(), safePageNum, safePageSize);
    }

    @Transactional(rollbackFor = Exception.class)
    public GraphOutboxEventResponse replayEvent(Long eventId, Long actorId) {
        GraphOutboxEvent event = outboxMapper.selectById(eventId);
        if (event == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "投影事件不存在");
        }
        if (!"FAILED".equals(event.getStatus()) && !"DEAD".equals(event.getStatus())) {
            throw new BusinessException(ResultCode.STATE_CONFLICT, "只有失败或死信事件可以重放");
        }
        // 批次整体重放，避免批次不完整导致无法再次消费
        outboxMapper.update(null, new LambdaUpdateWrapper<GraphOutboxEvent>()
                .eq(GraphOutboxEvent::getBatchId, event.getBatchId())
                .in(GraphOutboxEvent::getStatus, "FAILED", "DEAD")
                .set(GraphOutboxEvent::getStatus, "PENDING")
                .set(GraphOutboxEvent::getRetryCount, 0)
                .set(GraphOutboxEvent::getNextRetryAt, null)
                .set(GraphOutboxEvent::getErrorMessage, null)
                .set(GraphOutboxEvent::getLockedBy, null)
                .set(GraphOutboxEvent::getLockedUntil, null)
                .set(GraphOutboxEvent::getProcessedAt, null));
        refreshEventCounts(event.getProjectId());
        auditService.record(actorId, "GRAPH_PROJECTION_EVENT_REPLAY", "GRAPH_OUTBOX_EVENT", eventId,
                Map.of("batchId", event.getBatchId(), "projectId", event.getProjectId()));
        return toEventResponse(outboxMapper.selectById(eventId));
    }

    public PageResult<GraphRouteLogResponse> listRouteLogs(Long projectId, int pageNum, int pageSize) {
        int safePageNum = Math.max(pageNum, 1);
        int safePageSize = Math.min(Math.max(pageSize, 1), MAX_PAGE_SIZE);
        Page<GraphRouteLog> page = routeLogMapper.selectPage(new Page<>(safePageNum, safePageSize),
                new LambdaQueryWrapper<GraphRouteLog>()
                        .eq(projectId != null, GraphRouteLog::getProjectId, projectId)
                        .orderByDesc(GraphRouteLog::getId));
        List<GraphRouteLogResponse> records = page.getRecords().stream()
                .map(row -> new GraphRouteLogResponse(row.getId(), row.getProjectId(), row.getQueryType(),
                        row.getRequestedMode(), row.getActualEngine(),
                        row.getFallback() != null && row.getFallback() == 1, row.getFallbackReason(),
                        row.getDurationMs(), row.getResultNodes(), row.getResultEdges(),
                        row.getShadowDiffCount(), row.getCreatedAt()))
                .toList();
        return new PageResult<>(records, page.getTotal(), safePageNum, safePageSize);
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> updateEmergencyFallback(Long actorId, Boolean enabled) {
        if (enabled == null) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "请指定 enabled 开关值");
        }
        configService.update(actorId, Map.of(ConfigService.KEY_GRAPH_EMERGENCY_FALLBACK, enabled ? 1 : 0));
        emergencyCacheUntil = 0L;
        auditService.record(actorId, "GRAPH_EMERGENCY_FALLBACK", "PLATFORM_CONFIG", null,
                Map.of("key", ConfigService.KEY_GRAPH_EMERGENCY_FALLBACK, "enabled", enabled));
        Map<String, Object> result = new HashMap<>();
        result.put("key", ConfigService.KEY_GRAPH_EMERGENCY_FALLBACK);
        result.put("enabled", enabled);
        return result;
    }

    // ---- Worker / 回填状态维护 ----

    public void refreshEventCounts(Long projectId) {
        GraphProjection row = findRow(projectId);
        if (row == null) {
            return;
        }
        int pending = outboxMapper.countPendingByProject(projectId);
        int dead = outboxMapper.countDeadByProject(projectId);
        projectionMapper.update(null, new LambdaUpdateWrapper<GraphProjection>()
                .eq(GraphProjection::getId, row.getId())
                .set(GraphProjection::getPendingEvents, pending)
                .set(GraphProjection::getFailedEvents, dead));
    }

    public void updateBackfillProgress(Long projectId, int totalNodes, int processedNodes,
                                       int totalRelations, int processedRelations) {
        GraphProjection row = findRow(projectId);
        if (row == null) {
            return;
        }
        projectionMapper.update(null, new LambdaUpdateWrapper<GraphProjection>()
                .eq(GraphProjection::getId, row.getId())
                .set(GraphProjection::getTotalNodes, totalNodes)
                .set(GraphProjection::getProcessedNodes, processedNodes)
                .set(GraphProjection::getTotalRelations, totalRelations)
                .set(GraphProjection::getProcessedRelations, processedRelations));
    }

    public void markStatus(Long projectId, GraphProjectionStatus status) {
        GraphProjection row = findRow(projectId);
        if (row == null) {
            return;
        }
        projectionMapper.update(null, new LambdaUpdateWrapper<GraphProjection>()
                .eq(GraphProjection::getId, row.getId())
                .set(GraphProjection::getStatus, status.name()));
    }

    public void markCatchingUp(Long projectId) {
        GraphProjection row = findRow(projectId);
        if (row == null) {
            return;
        }
        projectionMapper.update(null, new LambdaUpdateWrapper<GraphProjection>()
                .eq(GraphProjection::getId, row.getId())
                .set(GraphProjection::getStatus, GraphProjectionStatus.CATCHING_UP.name())
                .set(GraphProjection::getLastSyncedAt, LocalDateTime.now())
                .set(GraphProjection::getDegradedReason, null)
                .set(GraphProjection::getErrorMessage, null));
    }

    public void markReady(Long projectId) {
        GraphProjection row = findRow(projectId);
        if (row == null) {
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        int pending = outboxMapper.countPendingByProject(projectId);
        int dead = outboxMapper.countDeadByProject(projectId);
        projectionMapper.update(null, new LambdaUpdateWrapper<GraphProjection>()
                .eq(GraphProjection::getId, row.getId())
                .set(GraphProjection::getStatus, GraphProjectionStatus.READY.name())
                .set(GraphProjection::getReadyAt, now)
                .set(GraphProjection::getLastSyncedAt, now)
                .set(GraphProjection::getPendingEvents, pending)
                .set(GraphProjection::getFailedEvents, dead)
                .set(GraphProjection::getDegradedReason, null)
                .set(GraphProjection::getErrorMessage, null));
        if (row.getBackfillTaskId() != null) {
            try {
                taskService.markCompleted(row.getBackfillTaskId(), 100);
            } catch (RuntimeException ex) {
                log.warn("回填任务完成标记失败 taskId={} cause={}", row.getBackfillTaskId(), ex.getMessage());
            }
        }
        log.info("项目图谱投影就绪 projectId={} taskId={}", projectId, row.getBackfillTaskId());
    }

    public void markDegraded(Long projectId, String reason) {
        GraphProjection row = findRow(projectId);
        if (row == null || GraphProjectionStatus.FAILED.name().equals(row.getStatus())) {
            return;
        }
        if (GraphProjectionStatus.DEGRADED.name().equals(row.getStatus())
                && reason != null && reason.equals(row.getDegradedReason())) {
            return;
        }
        projectionMapper.update(null, new LambdaUpdateWrapper<GraphProjection>()
                .eq(GraphProjection::getId, row.getId())
                .set(GraphProjection::getStatus, GraphProjectionStatus.DEGRADED.name())
                .set(GraphProjection::getDegradedReason, truncate(reason, 255)));
        log.warn("项目图谱投影降级 projectId={} reason={}", projectId, reason);
    }

    public void markBackfillFailed(Long projectId, String errorMessage) {
        GraphProjection row = findRow(projectId);
        if (row == null) {
            return;
        }
        projectionMapper.update(null, new LambdaUpdateWrapper<GraphProjection>()
                .eq(GraphProjection::getId, row.getId())
                .set(GraphProjection::getStatus, GraphProjectionStatus.FAILED.name())
                .set(GraphProjection::getErrorMessage, truncate(errorMessage, 1000)));
    }

    public void updateReconcileResult(Long projectId, int remainingDiff, boolean passed) {
        GraphProjection row = findRow(projectId);
        if (row == null) {
            return;
        }
        projectionMapper.update(null, new LambdaUpdateWrapper<GraphProjection>()
                .eq(GraphProjection::getId, row.getId())
                .set(GraphProjection::getLastReconciledAt, LocalDateTime.now())
                .set(GraphProjection::getLastReconcileDiff, remainingDiff));
        if (!passed) {
            markDegraded(projectId, "RECONCILE_DIFF");
        }
    }

    public GraphProjectionResponse toResponse(GraphProjection row, Project project) {
        if (row == null) {
            int pending = project == null ? 0 : outboxMapper.countPendingByProject(project.getId());
            int dead = project == null ? 0 : outboxMapper.countDeadByProject(project.getId());
            return new GraphProjectionResponse(project == null ? null : project.getId(),
                    project == null ? null : project.getName(),
                    GraphProjectionStatus.NOT_INITIALIZED.name(), null, null, 0, 0, 0, 0,
                    pending, dead, null, null, null, null, null, null, null);
        }
        return new GraphProjectionResponse(row.getProjectId(),
                project == null ? null : project.getName(), row.getStatus(), row.getBackfillTaskId(),
                row.getCheckpointEventId(), row.getTotalNodes(), row.getProcessedNodes(),
                row.getTotalRelations(), row.getProcessedRelations(), row.getPendingEvents(),
                row.getFailedEvents(), row.getLastSyncedAt(), row.getLastReconciledAt(),
                row.getLastReconcileDiff(), row.getReadyAt(), row.getDegradedReason(),
                row.getErrorMessage(), row.getUpdatedAt());
    }

    private GraphOutboxEventResponse toEventResponse(GraphOutboxEvent row) {
        return new GraphOutboxEventResponse(row.getId(), row.getEventId(), row.getProjectId(),
                row.getAggregateType(), row.getAggregateId(), row.getAggregateVersion(), row.getEventType(),
                row.getBatchId(), row.getBatchSequence(), row.getBatchSize(),
                JsonUtils.fromJson(row.getPayload(), Object.class), row.getStatus(), row.getRetryCount(),
                row.getMaxRetry(), row.getNextRetryAt(), row.getErrorMessage(), row.getCreatedAt(),
                row.getUpdatedAt(), row.getProcessedAt());
    }

    private Project requireProject(Long projectId) {
        Project project = projectMapper.selectById(projectId);
        if (project == null || (project.getDeleted() != null && project.getDeleted() != 0L)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "项目不存在或已删除");
        }
        return project;
    }

    private String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() > max ? value.substring(0, max) : value;
    }
}
