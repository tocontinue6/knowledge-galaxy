package com.researchos.graph.router;

import com.researchos.audit.AuditService;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.graph.KnowledgeGraphProperties;
import com.researchos.graph.projection.GraphRouteLog;
import com.researchos.graph.dto.CrossPaperExploreResponse;
import com.researchos.graph.dto.GraphPathExploreResponse;
import com.researchos.graph.dto.GraphQuery;
import com.researchos.graph.dto.KnowledgeGraphResponse;
import com.researchos.graph.neo4j.Neo4jClient;
import com.researchos.graph.projection.GraphProjectionService;
import com.researchos.graph.projection.mapper.GraphRouteLogMapper;
import com.researchos.graph.repo.mysql.MySqlGraphRepository;
import com.researchos.graph.repo.neo4j.Neo4jGraphRepository;
import org.junit.jupiter.api.Test;
import org.neo4j.driver.exceptions.ClientException;
import org.neo4j.driver.exceptions.ServiceUnavailableException;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 图查询路由：provider 选择、项目状态路由、条件强制回 MySQL、强制 Neo4j 未就绪 40900、
 * 紧急回退与瞬时故障自动回退 MySQL。
 */
class GraphQueryRouterTest {

    private final MySqlGraphRepository mysql = mock(MySqlGraphRepository.class);
    private final Neo4jGraphRepository neo4j = mock(Neo4jGraphRepository.class);
    private final Neo4jClient neo4jClient = mock(Neo4jClient.class);
    private final GraphProjectionService projectionService = mock(GraphProjectionService.class);
    private final GraphRouteLogMapper routeLogMapper = mock(GraphRouteLogMapper.class);
    private final GraphShadowComparer shadowComparer = mock(GraphShadowComparer.class);
    private final AuditService auditService = mock(AuditService.class);
    private final KnowledgeGraphProperties properties = new KnowledgeGraphProperties();
    private final GraphQueryRouter router = new GraphQueryRouter(mysql, neo4j, properties,
            new GraphQueryPolicy(), neo4jClient, new GraphRouteLogger(routeLogMapper), projectionService,
            shadowComparer, auditService);

    @Test
    void mysqlProviderShouldAlwaysUseMysql() {
        properties.setProvider("mysql");
        when(mysql.loadView(eq(1L), eq(2L), eq("USER"), any())).thenReturn(emptyGraph());

        router.loadView(1L, 2L, "USER", plainQuery());

        verify(mysql).loadView(eq(1L), eq(2L), eq("USER"), any());
        verify(neo4j, never()).loadView(anyLong(), anyLong(), anyString(), any());
    }

    @Test
    void autoProviderShouldUseMysqlWhenProjectNotReady() {
        properties.setProvider("auto");
        when(neo4jClient.isEnabled()).thenReturn(true);
        when(projectionService.isEmergencyFallbackEnabled()).thenReturn(false);
        when(projectionService.isReady(1L)).thenReturn(false);
        when(mysql.loadView(eq(1L), eq(2L), eq("USER"), any())).thenReturn(emptyGraph());

        router.loadView(1L, 2L, "USER", plainQuery());

        verify(mysql).loadView(eq(1L), eq(2L), eq("USER"), any());
        verify(neo4j, never()).loadView(anyLong(), anyLong(), anyString(), any());
    }

    @Test
    void autoProviderShouldUseNeo4jWhenProjectReady() {
        properties.setProvider("auto");
        when(neo4jClient.isEnabled()).thenReturn(true);
        when(projectionService.isEmergencyFallbackEnabled()).thenReturn(false);
        when(projectionService.isReady(1L)).thenReturn(true);
        when(neo4j.loadView(eq(1L), eq(2L), eq("USER"), any())).thenReturn(emptyGraph());

        router.loadView(1L, 2L, "USER", plainQuery());

        verify(neo4j).loadView(eq(1L), eq(2L), eq("USER"), any());
        verify(mysql, never()).loadView(anyLong(), anyLong(), anyString(), any());
    }

    @Test
    void neo4jProviderShouldUseNeo4jWhenReady() {
        properties.setProvider("neo4j");
        when(neo4jClient.isEnabled()).thenReturn(true);
        when(projectionService.isEmergencyFallbackEnabled()).thenReturn(false);
        when(projectionService.isReady(1L)).thenReturn(true);
        when(neo4j.loadView(eq(1L), eq(2L), eq("USER"), any())).thenReturn(emptyGraph());

        router.loadView(1L, 2L, "USER", plainQuery());

        verify(neo4j).loadView(eq(1L), eq(2L), eq("USER"), any());
        verify(mysql, never()).loadView(anyLong(), anyLong(), anyString(), any());
    }

    @Test
    void neo4jProviderShouldRejectNotReadyProjectWith40900() {
        properties.setProvider("neo4j");
        when(neo4jClient.isEnabled()).thenReturn(true);
        when(projectionService.isEmergencyFallbackEnabled()).thenReturn(false);
        when(projectionService.isReady(1L)).thenReturn(false);

        assertThatThrownBy(() -> router.loadView(1L, 2L, "USER", plainQuery()))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getResultCode())
                        .isEqualTo(ResultCode.STATE_CONFLICT));
        verify(mysql, never()).loadView(anyLong(), anyLong(), anyString(), any());
    }

    @Test
    void keywordOrPendingRelationsShouldForceMysqlEvenInNeo4jProvider() {
        properties.setProvider("neo4j");
        when(mysql.loadView(eq(1L), eq(2L), eq("USER"), any())).thenReturn(emptyGraph());
        GraphQuery keywordQuery = new GraphQuery("overview", "Transformer", null, null, null,
                null, null, null, null, false);

        router.loadView(1L, 2L, "USER", keywordQuery);

        verify(mysql).loadView(eq(1L), eq(2L), eq("USER"), any());
        verify(neo4j, never()).loadView(anyLong(), anyLong(), anyString(), any());
    }

    @Test
    void emergencySwitchShouldForceMysqlForAllProviders() {
        properties.setProvider("neo4j");
        when(neo4jClient.isEnabled()).thenReturn(true);
        when(projectionService.isEmergencyFallbackEnabled()).thenReturn(true);
        when(mysql.loadView(eq(1L), eq(2L), eq("USER"), any())).thenReturn(emptyGraph());

        router.loadView(1L, 2L, "USER", plainQuery());

        verify(mysql).loadView(eq(1L), eq(2L), eq("USER"), any());
        verify(neo4j, never()).loadView(anyLong(), anyLong(), anyString(), any());
        verify(routeLogMapper).insert(any(com.researchos.graph.projection.GraphRouteLog.class));
    }

    @Test
    void neo4jTransientFailureShouldFallbackToMysqlAndMarkDegraded() {
        properties.setProvider("auto");
        when(neo4jClient.isEnabled()).thenReturn(true);
        when(projectionService.isEmergencyFallbackEnabled()).thenReturn(false);
        when(projectionService.isReady(1L)).thenReturn(true);
        when(neo4j.loadView(eq(1L), eq(2L), eq("USER"), any()))
                .thenThrow(new ServiceUnavailableException("neo4j down"));
        when(mysql.loadView(eq(1L), eq(2L), eq("USER"), any())).thenReturn(emptyGraph());

        KnowledgeGraphResponse response = router.loadView(1L, 2L, "USER", plainQuery());

        assertThat(response).isNotNull();
        verify(mysql).loadView(eq(1L), eq(2L), eq("USER"), any());
        verify(projectionService).markDegraded(eq(1L), anyString());
    }

    @Test
    void neo4jProviderShouldRoutePathsToNeo4jWhenReady() {
        properties.setProvider("neo4j");
        when(neo4jClient.isEnabled()).thenReturn(true);
        when(projectionService.isEmergencyFallbackEnabled()).thenReturn(false);
        when(projectionService.isReady(1L)).thenReturn(true);
        GraphPathExploreResponse response = new GraphPathExploreResponse(1L, 2L, 3, false,
                List.of(), List.of());
        when(neo4j.paths(eq(1L), eq(2L), eq("USER"), eq(3L), eq(4L), any(), any())).thenReturn(response);

        router.paths(1L, 2L, "USER", 3L, 4L, 3, 5);

        verify(neo4j).paths(eq(1L), eq(2L), eq("USER"), eq(3L), eq(4L), any(), any());
        verify(mysql, never()).paths(anyLong(), anyLong(), anyString(), anyLong(), anyLong(), any(), any());
    }

    @Test
    void shadowProviderShouldReturnMysqlAndTriggerShadowCompare() {
        properties.setProvider("neo4j_shadow");
        when(neo4jClient.isEnabled()).thenReturn(true);
        when(projectionService.isEmergencyFallbackEnabled()).thenReturn(false);
        when(projectionService.isReady(1L)).thenReturn(true);
        when(mysql.loadView(eq(1L), eq(2L), eq("USER"), any())).thenReturn(emptyGraph());
        when(routeLogMapper.insert(any(GraphRouteLog.class))).thenAnswer(invocation -> {
            GraphRouteLog row = invocation.getArgument(0);
            row.setId(99L);
            return 1;
        });

        KnowledgeGraphResponse response = router.loadView(1L, 2L, "USER", plainQuery());

        assertThat(response).isNotNull();
        verify(mysql).loadView(eq(1L), eq(2L), eq("USER"), any());
        verify(neo4j, never()).loadView(anyLong(), anyLong(), anyString(), any());
        verify(shadowComparer).compareView(eq(1L), eq(99L), any(), any(), any());
    }

    @Test
    void shadowProviderShouldSkipCompareWhenProjectNotReady() {
        properties.setProvider("neo4j_shadow");
        when(neo4jClient.isEnabled()).thenReturn(true);
        when(projectionService.isEmergencyFallbackEnabled()).thenReturn(false);
        when(projectionService.isReady(1L)).thenReturn(false);
        when(mysql.loadView(eq(1L), eq(2L), eq("USER"), any())).thenReturn(emptyGraph());

        router.loadView(1L, 2L, "USER", plainQuery());

        verify(mysql).loadView(eq(1L), eq(2L), eq("USER"), any());
        verify(shadowComparer, never()).compareView(anyLong(), any(), any(), any(), any());
    }

    @Test
    void engineErrorShouldFallbackRecordAuditAndMarkDegraded() {
        properties.setProvider("auto");
        when(neo4jClient.isEnabled()).thenReturn(true);
        when(projectionService.isEmergencyFallbackEnabled()).thenReturn(false);
        when(projectionService.isReady(1L)).thenReturn(true);
        when(neo4j.loadView(eq(1L), eq(2L), eq("USER"), any()))
                .thenThrow(new ClientException("Neo.ClientError.Statement.SyntaxError", "bad cypher"));
        when(mysql.loadView(eq(1L), eq(2L), eq("USER"), any())).thenReturn(emptyGraph());

        KnowledgeGraphResponse response = router.loadView(1L, 2L, "USER", plainQuery());

        assertThat(response).isNotNull();
        verify(mysql).loadView(eq(1L), eq(2L), eq("USER"), any());
        verify(projectionService).markDegraded(1L, "ENGINE_ERROR");
        verify(auditService).record(isNull(), eq("GRAPH_ENGINE_ERROR"), eq("PROJECT"), eq(1L), any());
    }

    @Test
    void autoProviderShouldRouteCrossPaperToNeo4jWhenReady() {
        properties.setProvider("auto");
        when(neo4jClient.isEnabled()).thenReturn(true);
        when(projectionService.isEmergencyFallbackEnabled()).thenReturn(false);
        when(projectionService.isReady(1L)).thenReturn(true);
        CrossPaperExploreResponse response = new CrossPaperExploreResponse(5L, "t", "METHOD", "note", List.of());
        when(neo4j.crossPaper(eq(1L), eq(2L), eq("USER"), eq(5L))).thenReturn(response);

        router.crossPaper(1L, 2L, "USER", 5L);

        verify(neo4j).crossPaper(eq(1L), eq(2L), eq("USER"), eq(5L));
        verify(mysql, never()).crossPaper(anyLong(), anyLong(), anyString(), anyLong());
    }

    private GraphQuery plainQuery() {
        return new GraphQuery("overview", null, null, null, null, null, null, null, null, false);
    }

    private KnowledgeGraphResponse emptyGraph() {
        return new KnowledgeGraphResponse(List.of(), List.of(), null, "overview", Map.of(), false);
    }
}
