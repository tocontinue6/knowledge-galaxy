package com.researchos.graph.projection;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.researchos.graph.KnowledgeGraphProperties;
import com.researchos.graph.neo4j.Neo4jClient;
import com.researchos.graph.neo4j.Neo4jGraphWriter;
import com.researchos.graph.projection.mapper.GraphOutboxMapper;
import com.researchos.graph.projection.mapper.GraphProjectionMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Outbox Worker：批次完整性校验、单事务写入、失败指数退避与超限转 DEAD。
 */
class GraphProjectionWorkerTest {

    private final Neo4jClient neo4jClient = mock(Neo4jClient.class);
    private final Neo4jGraphWriter writer = mock(Neo4jGraphWriter.class);
    private final GraphOutboxMapper outboxMapper = mock(GraphOutboxMapper.class);
    private final GraphProjectionMapper projectionMapper = mock(GraphProjectionMapper.class);
    private final GraphProjectionService projectionService = mock(GraphProjectionService.class);
    private final GraphReconciliationService reconciliationService = mock(GraphReconciliationService.class);
    private final KnowledgeGraphProperties properties = new KnowledgeGraphProperties();
    private GraphProjectionWorker worker;

    @BeforeEach
    void setUp() {
        worker = new GraphProjectionWorker(neo4jClient, writer, outboxMapper, projectionMapper,
                projectionService, reconciliationService, properties);
        when(neo4jClient.isEnabled()).thenReturn(true);
        when(outboxMapper.recoverExpiredLeases()).thenReturn(0);
        when(projectionMapper.selectList(any(Wrapper.class))).thenReturn(List.of());
    }

    @Test
    void completeBatchShouldBeAppliedInOneTransactionAndMarkedSucceeded() {
        stubBatch("batch-1", 1, event(94L, 1, 0, 5));
        when(outboxMapper.claimBatch(eq("batch-1"), anyString(), any(LocalDateTime.class))).thenReturn(1);
        when(outboxMapper.selectClaimedBatch(eq("batch-1"), anyString()))
                .thenReturn(List.of(event(94L, 1, 0, 5)));
        when(outboxMapper.countByBatch("batch-1")).thenReturn(1);

        worker.poll();

        verify(writer).applyBatch(any());
        verify(outboxMapper).markBatchSucceeded(eq("batch-1"), anyString());
        verify(outboxMapper, never()).markBatchFailed(anyString(), anyString(), anyString(),
                anyInt(), any(), anyString());
        verify(projectionService).refreshEventCounts(94L);
    }

    @Test
    void incompleteBatchShouldBeReleasedWithoutApplying() {
        GraphOutboxEvent partial = event(94L, 1, 0, 5);
        partial.setBatchSize(2);
        stubBatch("batch-2", 1, partial);
        when(outboxMapper.claimBatch(eq("batch-2"), anyString(), any(LocalDateTime.class))).thenReturn(1);
        when(outboxMapper.selectClaimedBatch(eq("batch-2"), anyString())).thenReturn(List.of(partial));
        when(outboxMapper.countByBatch("batch-2")).thenReturn(2);

        worker.poll();

        verify(writer, never()).applyBatch(any());
        verify(outboxMapper).releaseClaim(anyString());
    }

    @Test
    void endpointMissingFailureShouldRetryWithBackoff() {
        GraphOutboxEvent failed = event(94L, 1, 0, 5);
        stubBatch("batch-3", 1, failed);
        when(outboxMapper.claimBatch(eq("batch-3"), anyString(), any(LocalDateTime.class))).thenReturn(1);
        when(outboxMapper.selectClaimedBatch(eq("batch-3"), anyString())).thenReturn(List.of(failed));
        when(outboxMapper.countByBatch("batch-3")).thenReturn(1);
        org.mockito.Mockito.doThrow(new EndpointMissingException("关系端点缺失 relationId=1"))
                .when(writer).applyBatch(any());

        worker.poll();

        ArgumentCaptor<LocalDateTime> nextRetry = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(outboxMapper).markBatchFailed(eq("batch-3"), anyString(), eq("FAILED"), eq(1),
                nextRetry.capture(), contains("端点缺失"));
        assertThat(nextRetry.getValue()).isAfter(LocalDateTime.now());
        verify(outboxMapper, never()).markBatchSucceeded(anyString(), anyString());
    }

    @Test
    void failureReachingMaxRetryShouldBecomeDead() {
        GraphOutboxEvent dead = event(94L, 1, 4, 5);
        stubBatch("batch-4", 1, dead);
        when(outboxMapper.claimBatch(eq("batch-4"), anyString(), any(LocalDateTime.class))).thenReturn(1);
        when(outboxMapper.selectClaimedBatch(eq("batch-4"), anyString())).thenReturn(List.of(dead));
        when(outboxMapper.countByBatch("batch-4")).thenReturn(1);
        org.mockito.Mockito.doThrow(new RuntimeException("cypher failed"))
                .when(writer).applyBatch(any());

        worker.poll();

        verify(outboxMapper).markBatchFailed(eq("batch-4"), anyString(), eq("DEAD"), eq(5),
                isNull(), contains("cypher failed"));
    }

    private void stubBatch(String batchId, int limit, GraphOutboxEvent event) {
        when(outboxMapper.findReadyBatchIds(anyInt())).thenReturn(List.of(batchId));
    }

    private GraphOutboxEvent event(Long projectId, int sequence, int retryCount, int maxRetry) {
        GraphOutboxEvent event = new GraphOutboxEvent();
        event.setProjectId(projectId);
        event.setBatchId("batch");
        event.setBatchSequence(sequence);
        event.setBatchSize(1);
        event.setRetryCount(retryCount);
        event.setMaxRetry(maxRetry);
        event.setEventType("node.upsert");
        event.setPayload("{}");
        return event;
    }
}
