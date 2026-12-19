package com.researchos.graph.router;

import com.researchos.audit.AuditService;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.graph.KnowledgeGraphProperties;
import com.researchos.graph.dto.CrossPaperExploreResponse;
import com.researchos.graph.dto.GraphPathExploreResponse;
import com.researchos.graph.dto.GraphQuery;
import com.researchos.graph.dto.KnowledgeGraphResponse;
import com.researchos.graph.neo4j.Neo4jClient;
import com.researchos.graph.projection.GraphProjectionService;
import com.researchos.graph.repo.GraphRepository;
import com.researchos.graph.repo.mysql.MySqlGraphRepository;
import com.researchos.graph.repo.neo4j.Neo4jGraphRepository;
import org.neo4j.driver.exceptions.ClientException;
import org.neo4j.driver.exceptions.Neo4jException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * 图查询路由入口：按 provider、项目投影状态与查询条件选择 MySQL 或 Neo4j 实现。
 *
 * <p>provider=auto 时仅 READY 项目走 Neo4j，其余走 MySQL；provider=neo4j 强制 Neo4j，
 * 项目未 READY 返回 40900；provider=neo4j_shadow 以 MySQL 为正式结果，READY 项目异步对比 Neo4j；
 * 全局紧急开关开启时所有项目强制 MySQL。
 * 带关键词、来源论文或待审核边的查询由 {@link GraphQueryPolicy} 强制回 MySQL。
 * Neo4j 瞬时故障与 Cypher 程序缺陷分别记录原因并回退 MySQL。</p>
 */
@Component
public class GraphQueryRouter {

    private static final Logger log = LoggerFactory.getLogger(GraphQueryRouter.class);

    private final MySqlGraphRepository mysqlRepository;
    private final Neo4jGraphRepository neo4jRepository;
    private final KnowledgeGraphProperties properties;
    private final GraphQueryPolicy policy;
    private final Neo4jClient neo4jClient;
    private final GraphRouteLogger routeLogger;
    private final GraphProjectionService projectionService;
    private final GraphShadowComparer shadowComparer;
    private final AuditService auditService;

    public GraphQueryRouter(MySqlGraphRepository mysqlRepository,
                            Neo4jGraphRepository neo4jRepository,
                            KnowledgeGraphProperties properties,
                            GraphQueryPolicy policy,
                            Neo4jClient neo4jClient,
                            GraphRouteLogger routeLogger,
                            GraphProjectionService projectionService,
                            GraphShadowComparer shadowComparer,
                            AuditService auditService) {
        this.mysqlRepository = mysqlRepository;
        this.neo4jRepository = neo4jRepository;
        this.properties = properties;
        this.policy = policy;
        this.neo4jClient = neo4jClient;
        this.routeLogger = routeLogger;
        this.projectionService = projectionService;
        this.shadowComparer = shadowComparer;
        this.auditService = auditService;
    }

    public KnowledgeGraphResponse loadView(Long projectId, Long userId, String roleCode, GraphQuery query) {
        long started = System.currentTimeMillis();
        RouteDecision decision = decide(projectId, query);
        if (decision.shadow()) {
            KnowledgeGraphResponse formal = mysqlRepository.loadView(projectId, userId, roleCode, query);
            int[] count = viewCounts(formal);
            Long logId = routeLogger.log(projectId, "VIEW", provider(), "MYSQL", false, null,
                    System.currentTimeMillis() - started, count[0], count[1]);
            shadowComparer.compareView(projectId, logId, query, formal,
                    () -> neo4jRepository.loadView(projectId, userId, roleCode, query));
            return formal;
        }
        return execute(projectId, "VIEW", decision, started,
                () -> decision.repository().loadView(projectId, userId, roleCode, query),
                () -> mysqlRepository.loadView(projectId, userId, roleCode, query),
                this::viewCounts);
    }

    public GraphPathExploreResponse paths(Long projectId, Long userId, String roleCode,
                                          Long sourceId, Long targetId, Integer maxDepth, Integer maxPaths) {
        long started = System.currentTimeMillis();
        RouteDecision decision = decide(projectId, null);
        if (decision.shadow()) {
            GraphPathExploreResponse formal = mysqlRepository.paths(projectId, userId, roleCode,
                    sourceId, targetId, maxDepth, maxPaths);
            int[] count = pathCounts(formal);
            Long logId = routeLogger.log(projectId, "PATH", provider(), "MYSQL", false, null,
                    System.currentTimeMillis() - started, count[0], count[1]);
            shadowComparer.comparePaths(projectId, logId, formal,
                    () -> neo4jRepository.paths(projectId, userId, roleCode,
                            sourceId, targetId, maxDepth, maxPaths));
            return formal;
        }
        return execute(projectId, "PATH", decision, started,
                () -> decision.repository().paths(projectId, userId, roleCode,
                        sourceId, targetId, maxDepth, maxPaths),
                () -> mysqlRepository.paths(projectId, userId, roleCode,
                        sourceId, targetId, maxDepth, maxPaths),
                this::pathCounts);
    }

    public CrossPaperExploreResponse crossPaper(Long projectId, Long userId, String roleCode,
                                                Long knowledgeId) {
        long started = System.currentTimeMillis();
        RouteDecision decision = decide(projectId, null);
        if (decision.shadow()) {
            CrossPaperExploreResponse formal = mysqlRepository.crossPaper(projectId, userId, roleCode,
                    knowledgeId);
            int[] count = crossPaperCounts(formal);
            Long logId = routeLogger.log(projectId, "CROSS_PAPER", provider(), "MYSQL", false, null,
                    System.currentTimeMillis() - started, count[0], count[1]);
            shadowComparer.compareCrossPaper(projectId, logId, formal,
                    () -> neo4jRepository.crossPaper(projectId, userId, roleCode, knowledgeId));
            return formal;
        }
        return execute(projectId, "CROSS_PAPER", decision, started,
                () -> decision.repository().crossPaper(projectId, userId, roleCode, knowledgeId),
                () -> mysqlRepository.crossPaper(projectId, userId, roleCode, knowledgeId),
                this::crossPaperCounts);
    }

    private <T> T execute(Long projectId, String queryType, RouteDecision decision, long started,
                          Supplier<T> primary, Supplier<T> fallback, Function<T, int[]> counts) {
        try {
            T result = primary.get();
            int[] count = counts.apply(result);
            routeLogger.log(projectId, queryType, provider(), engine(decision.repository()),
                    decision.fallback(), decision.fallbackReason(), System.currentTimeMillis() - started,
                    count[0], count[1]);
            return result;
        } catch (RuntimeException ex) {
            String reason = classifyNeo4jFailure(ex);
            if (decision.repository() == neo4jRepository && reason != null
                    && properties.isFallbackToMysql()) {
                recordFailure(projectId, queryType, reason, ex);
                T result = fallback.get();
                int[] count = counts.apply(result);
                routeLogger.log(projectId, queryType, provider(), "MYSQL", true, reason,
                        System.currentTimeMillis() - started, count[0], count[1]);
                return result;
            }
            throw ex;
        }
    }

    private void recordFailure(Long projectId, String queryType, String reason, RuntimeException ex) {
        if ("ENGINE_ERROR".equals(reason)) {
            projectionService.markDegraded(projectId, "ENGINE_ERROR");
            log.error("Neo4j 查询引擎错误（Cypher 或数据结构缺陷）projectId={} queryType={} cause={}",
                    projectId, queryType, ex.getMessage());
            auditService.record(null, "GRAPH_ENGINE_ERROR", "PROJECT", projectId,
                    Map.of("queryType", queryType, "reason", "ENGINE_ERROR",
                            "message", truncate(ex.getMessage(), 500)));
        } else {
            projectionService.markDegraded(projectId, "NEO4J_UNAVAILABLE");
            log.warn("Neo4j 查询瞬时故障，回退 MySQL projectId={} queryType={} cause={}",
                    projectId, queryType, ex.getMessage());
        }
    }

    private RouteDecision decide(Long projectId, GraphQuery query) {
        String provider = provider();
        if (policy.requiresMysql(query)) {
            return new RouteDecision(mysqlRepository, false, null, false);
        }
        if ("mysql".equals(provider)) {
            return new RouteDecision(mysqlRepository, false, null, false);
        }
        if (projectionService.isEmergencyFallbackEnabled()) {
            return new RouteDecision(mysqlRepository, true, "EMERGENCY", false);
        }
        if ("neo4j_shadow".equals(provider)) {
            if (!neo4jClient.isEnabled()) {
                return new RouteDecision(mysqlRepository, false, null, false);
            }
            if (!projectionService.isReady(projectId)) {
                return new RouteDecision(mysqlRepository, false, "NOT_READY", false);
            }
            return new RouteDecision(mysqlRepository, false, null, true);
        }
        if ("neo4j".equals(provider)) {
            if (!neo4jClient.isEnabled()) {
                throw new BusinessException(ResultCode.STATE_CONFLICT, "Neo4j 未启用，无法执行强制 Neo4j 查询");
            }
            if (!projectionService.isReady(projectId)) {
                throw new BusinessException(ResultCode.STATE_CONFLICT, "项目图谱投影尚未就绪，请先完成回填与对账");
            }
            return new RouteDecision(neo4jRepository, false, null, false);
        }
        // auto：按项目投影状态路由
        if (!neo4jClient.isEnabled()) {
            return new RouteDecision(mysqlRepository, false, null, false);
        }
        if (!projectionService.isReady(projectId)) {
            return new RouteDecision(mysqlRepository, false, "NOT_READY", false);
        }
        return new RouteDecision(neo4jRepository, false, null, false);
    }

    private String classifyNeo4jFailure(RuntimeException ex) {
        if (ex instanceof ClientException) {
            return "ENGINE_ERROR";
        }
        if (ex instanceof Neo4jException) {
            return "TRANSIENT";
        }
        return null;
    }

    private int[] viewCounts(KnowledgeGraphResponse response) {
        return response == null ? new int[]{0, 0}
                : new int[]{response.nodes().size(), response.edges().size()};
    }

    private int[] pathCounts(GraphPathExploreResponse response) {
        return response == null ? new int[]{0, 0}
                : new int[]{response.nodes().size(), response.paths().size()};
    }

    private int[] crossPaperCounts(CrossPaperExploreResponse response) {
        return response == null ? new int[]{0, 0} : new int[]{0, response.groups().size()};
    }

    private String truncate(String value, int max) {
        if (value == null) {
            return "";
        }
        return value.length() > max ? value.substring(0, max) : value;
    }

    private String provider() {
        String raw = properties.getProvider();
        return raw == null || raw.isBlank() ? "auto" : raw.trim().toLowerCase(Locale.ROOT);
    }

    private String engine(GraphRepository repository) {
        return repository == neo4jRepository ? "NEO4J" : "MYSQL";
    }

    private record RouteDecision(GraphRepository repository, boolean fallback,
                                 String fallbackReason, boolean shadow) {
    }
}
