package com.researchos.graph.projection;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.researchos.graph.KnowledgeGraphProperties;
import com.researchos.graph.neo4j.Neo4jClient;
import com.researchos.graph.neo4j.Neo4jGraphWriter;
import com.researchos.graph.projection.mapper.GraphOutboxMapper;
import com.researchos.graph.projection.mapper.GraphProjectionMapper;
import org.neo4j.driver.exceptions.ClientException;
import org.neo4j.driver.exceptions.Neo4jException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * 图谱投影 Outbox Worker：领取批次、等批次齐全、单事务写 Neo4j、指数退避重试与死信，
 * 并推进 CATCHING_UP / DEGRADED 项目完成追平、对账与 READY 判定。
 */
@Component
public class GraphProjectionWorker {

    private static final Logger log = LoggerFactory.getLogger(GraphProjectionWorker.class);
    private static final int MAX_BATCHES_PER_TICK = 10;

    private final Neo4jClient neo4jClient;
    private final Neo4jGraphWriter writer;
    private final GraphOutboxMapper outboxMapper;
    private final GraphProjectionMapper projectionMapper;
    private final GraphProjectionService projectionService;
    private final GraphReconciliationService reconciliationService;
    private final KnowledgeGraphProperties properties;
    private final String workerId;

    public GraphProjectionWorker(Neo4jClient neo4jClient, Neo4jGraphWriter writer,
                                 GraphOutboxMapper outboxMapper,
                                 GraphProjectionMapper projectionMapper,
                                 GraphProjectionService projectionService,
                                 GraphReconciliationService reconciliationService,
                                 KnowledgeGraphProperties properties) {
        this.neo4jClient = neo4jClient;
        this.writer = writer;
        this.outboxMapper = outboxMapper;
        this.projectionMapper = projectionMapper;
        this.projectionService = projectionService;
        this.reconciliationService = reconciliationService;
        this.properties = properties;
        this.workerId = "worker-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }

    @Scheduled(fixedDelayString = "${app.knowledge-graph.projection.poll-interval-ms:1500}", initialDelay = 6000)
    public void poll() {
        if (!neo4jClient.isEnabled()) {
            return;
        }
        try {
            outboxMapper.recoverExpiredLeases();
        } catch (RuntimeException ex) {
            log.warn("回收投影事件租约失败：{}", ex.getMessage());
        }
        try {
            processBatches();
        } catch (RuntimeException ex) {
            log.warn("投影事件消费异常：{}", ex.getMessage());
        }
        try {
            advanceProjects();
        } catch (RuntimeException ex) {
            log.warn("项目投影状态推进异常：{}", ex.getMessage());
        }
    }

    private void processBatches() {
        List<String> batchIds = outboxMapper.findReadyBatchIds(MAX_BATCHES_PER_TICK);
        Set<Long> touchedProjects = new HashSet<>();
        for (String batchId : batchIds) {
            String token = workerId + "-" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
            LocalDateTime lockedUntil = LocalDateTime.now()
                    .plusSeconds(Math.max(properties.getProjection().getLeaseSeconds(), 5));
            int claimed = outboxMapper.claimBatch(batchId, token, lockedUntil);
            if (claimed == 0) {
                continue;
            }
            List<GraphOutboxEvent> events = outboxMapper.selectClaimedBatch(batchId, token);
            if (!isCompleteBatch(batchId, events, claimed)) {
                outboxMapper.releaseClaim(token);
                continue;
            }
            Long projectId = events.get(0).getProjectId();
            touchedProjects.add(projectId);
            try {
                writer.applyBatch(events);
                outboxMapper.markBatchSucceeded(batchId, token);
            } catch (RuntimeException ex) {
                handleFailure(batchId, token, events, ex);
            }
        }
        for (Long projectId : touchedProjects) {
            try {
                projectionService.refreshEventCounts(projectId);
            } catch (RuntimeException ex) {
                log.warn("刷新投影事件计数失败 projectId={} cause={}", projectId, ex.getMessage());
            }
        }
    }

    private boolean isCompleteBatch(String batchId, List<GraphOutboxEvent> events, int claimed) {
        if (events.isEmpty() || events.size() != claimed) {
            return false;
        }
        Integer batchSize = events.get(0).getBatchSize();
        if (batchSize == null || batchSize <= 0 || claimed != batchSize) {
            return false;
        }
        if (outboxMapper.countByBatch(batchId) != batchSize) {
            return false;
        }
        for (int index = 0; index < events.size(); index++) {
            Integer sequence = events.get(index).getBatchSequence();
            if (sequence == null || sequence != index + 1) {
                return false;
            }
        }
        return true;
    }

    private void handleFailure(String batchId, String token, List<GraphOutboxEvent> events,
                               RuntimeException ex) {
        GraphOutboxEvent first = events.get(0);
        int retryCount = first.getRetryCount() == null ? 0 : first.getRetryCount();
        int maxRetry = first.getMaxRetry() == null ? properties.getProjection().getMaxRetry()
                : first.getMaxRetry();
        int nextRetryCount = retryCount + 1;
        String status;
        LocalDateTime nextRetryAt = null;
        if (nextRetryCount >= maxRetry) {
            status = "DEAD";
        } else {
            status = "FAILED";
            long delayMinutes = 1L << Math.min(retryCount, 10);
            nextRetryAt = LocalDateTime.now().plusMinutes(delayMinutes);
        }
        String message = ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage();
        if (message.length() > 1000) {
            message = message.substring(0, 1000);
        }
        outboxMapper.markBatchFailed(batchId, token, status, nextRetryCount, nextRetryAt, message);
        log.warn("投影批次处理失败 batchId={} projectId={} status={} retry={} cause={}",
                batchId, first.getProjectId(), status, nextRetryCount, message);
        if (ex instanceof Neo4jException && GraphProjectionStatus.READY.name()
                .equals(projectionService.statusOf(first.getProjectId()))) {
            projectionService.markDegraded(first.getProjectId(),
                    ex instanceof ClientException ? "ENGINE_ERROR" : "NEO4J_UNAVAILABLE");
        }
    }

    private void advanceProjects() {
        List<GraphProjection> candidates = projectionMapper.selectList(
                new LambdaQueryWrapper<GraphProjection>()
                        .eq(GraphProjection::getDeleted, 0L)
                        .in(GraphProjection::getStatus,
                                GraphProjectionStatus.CATCHING_UP.name(),
                                GraphProjectionStatus.DEGRADED.name()));
        for (GraphProjection candidate : candidates) {
            Long projectId = candidate.getProjectId();
            try {
                advanceProject(projectId);
            } catch (RuntimeException ex) {
                log.warn("项目投影状态推进失败 projectId={} cause={}", projectId, ex.getMessage());
                projectionService.markDegraded(projectId, "NEO4J_UNAVAILABLE");
            }
        }
    }

    private void advanceProject(Long projectId) {
        projectionService.refreshEventCounts(projectId);
        GraphProjection fresh = projectionService.findRow(projectId);
        if (fresh == null) {
            return;
        }
        int pending = fresh.getPendingEvents() == null ? 0 : fresh.getPendingEvents();
        int dead = fresh.getFailedEvents() == null ? 0 : fresh.getFailedEvents();
        if (GraphProjectionStatus.DEGRADED.name().equals(fresh.getStatus())) {
            if (dead > 0 || pending > 0) {
                return;
            }
            if (!neo4jClient.ping().ok()) {
                return;
            }
            projectionService.markCatchingUp(projectId);
            fresh = projectionService.findRow(projectId);
            if (fresh == null) {
                return;
            }
        }
        if (!GraphProjectionStatus.CATCHING_UP.name().equals(fresh.getStatus())) {
            return;
        }
        if (dead > 0) {
            projectionService.markDegraded(projectId, "EVENTS_DEAD");
            return;
        }
        if (pending > 0) {
            return;
        }
        GraphReconciliationService.ReconcileResult result = reconciliationService.reconcile(projectId);
        GraphReconciliationService.SelfCheckResult selfCheck = reconciliationService.selfCheck(projectId);
        boolean passed = result.remainingDiff() == 0 && selfCheck.passed();
        projectionService.updateReconcileResult(projectId, result.remainingDiff(), passed);
        if (passed) {
            projectionService.markReady(projectId);
        } else {
            projectionService.markDegraded(projectId,
                    selfCheck.passed() ? "RECONCILE_DIFF" : "SELF_CHECK_FAILED");
            log.warn("项目投影就绪校验未通过 projectId={} remainingDiff={} selfCheck={}",
                    projectId, result.remainingDiff(), selfCheck.message());
        }
    }
}
