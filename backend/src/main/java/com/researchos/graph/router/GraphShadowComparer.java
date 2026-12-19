package com.researchos.graph.router;

import com.researchos.graph.KnowledgeGraphProperties;
import com.researchos.graph.dto.CrossPaperExploreResponse;
import com.researchos.graph.dto.CrossPaperGroupResponse;
import com.researchos.graph.dto.CrossPaperItemResponse;
import com.researchos.graph.dto.CrossPaperMatchResponse;
import com.researchos.graph.dto.GraphEdgeResponse;
import com.researchos.graph.dto.GraphNodeResponse;
import com.researchos.graph.dto.GraphPathExploreResponse;
import com.researchos.graph.dto.GraphPathResponse;
import com.researchos.graph.dto.GraphQuery;
import com.researchos.graph.dto.KnowledgeGraphResponse;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * Shadow 查询对比：MySQL 返回正式结果后，异步执行同语义 Neo4j 查询并比较结果差异。
 *
 * <p>对比在独立守护线程池执行，受 shadow.timeout-ms 超时与 sample-rate 采样控制；
 * 任何超时或异常都只记录日志，不影响正式查询结果与响应耗时。</p>
 */
@Component
public class GraphShadowComparer {

    private static final Logger log = LoggerFactory.getLogger(GraphShadowComparer.class);

    private final GraphRouteLogger routeLogger;
    private final KnowledgeGraphProperties properties;
    private final ExecutorService executor;

    public GraphShadowComparer(GraphRouteLogger routeLogger, KnowledgeGraphProperties properties) {
        this.routeLogger = routeLogger;
        this.properties = properties;
        this.executor = Executors.newFixedThreadPool(2, runnable -> {
            Thread thread = new Thread(runnable, "graph-shadow");
            thread.setDaemon(true);
            return thread;
        });
    }

    public void compareView(Long projectId, Long routeLogId, GraphQuery query,
                            KnowledgeGraphResponse mysqlResult,
                            Supplier<KnowledgeGraphResponse> neo4jSupplier) {
        if (!shouldSample()) {
            return;
        }
        submit(projectId, routeLogId, "VIEW", () -> viewDiffCount(mysqlResult, neo4jSupplier.get()));
    }

    public void comparePaths(Long projectId, Long routeLogId,
                             GraphPathExploreResponse mysqlResult,
                             Supplier<GraphPathExploreResponse> neo4jSupplier) {
        if (!shouldSample()) {
            return;
        }
        submit(projectId, routeLogId, "PATH", () -> pathDiffCount(mysqlResult, neo4jSupplier.get()));
    }

    public void compareCrossPaper(Long projectId, Long routeLogId,
                                  CrossPaperExploreResponse mysqlResult,
                                  Supplier<CrossPaperExploreResponse> neo4jSupplier) {
        if (!shouldSample()) {
            return;
        }
        submit(projectId, routeLogId, "CROSS_PAPER",
                () -> crossPaperDiffCount(mysqlResult, neo4jSupplier.get()));
    }

    private void submit(Long projectId, Long routeLogId, String queryType, Supplier<Integer> task) {
        long timeoutMs = properties.getShadow().getTimeoutMs() > 0
                ? properties.getShadow().getTimeoutMs() : 300L;
        try {
            CompletableFuture.supplyAsync(task, executor)
                    .orTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                    .whenComplete((diff, ex) -> {
                        if (ex != null) {
                            log.warn("图谱 Shadow 对比超时或失败 projectId={} queryType={} cause={}",
                                    projectId, queryType, rootMessage(ex));
                            return;
                        }
                        int diffCount = diff == null ? 0 : diff;
                        routeLogger.updateShadowDiff(routeLogId, diffCount);
                        if (diffCount > 0) {
                            log.warn("图谱 Shadow 差异 projectId={} queryType={} diffCount={}",
                                    projectId, queryType, diffCount);
                        } else {
                            log.debug("图谱 Shadow 一致 projectId={} queryType={}", projectId, queryType);
                        }
                    });
        } catch (RuntimeException ex) {
            log.warn("图谱 Shadow 任务提交失败 projectId={} queryType={} cause={}",
                    projectId, queryType, ex.getMessage());
        }
    }

    private boolean shouldSample() {
        double rate = properties.getShadow().getSampleRate();
        if (rate >= 1.0d) {
            return true;
        }
        if (rate <= 0.0d) {
            return false;
        }
        return ThreadLocalRandom.current().nextDouble() < rate;
    }

    /** 视图差异：节点 ID 集合对称差 + 关系 ID 集合对称差 */
    static int viewDiffCount(KnowledgeGraphResponse mysql, KnowledgeGraphResponse neo4j) {
        if (mysql == null && neo4j == null) {
            return 0;
        }
        if (mysql == null || neo4j == null) {
            return 1;
        }
        Set<Long> mysqlNodes = new HashSet<>();
        for (GraphNodeResponse node : mysql.nodes()) {
            if (node != null && node.id() != null) {
                mysqlNodes.add(node.id());
            }
        }
        Set<Long> neo4jNodes = new HashSet<>();
        for (GraphNodeResponse node : neo4j.nodes()) {
            if (node != null && node.id() != null) {
                neo4jNodes.add(node.id());
            }
        }
        Set<Long> mysqlEdges = new HashSet<>();
        for (GraphEdgeResponse edge : mysql.edges()) {
            if (edge != null && edge.id() != null) {
                mysqlEdges.add(edge.id());
            }
        }
        Set<Long> neo4jEdges = new HashSet<>();
        for (GraphEdgeResponse edge : neo4j.edges()) {
            if (edge != null && edge.id() != null) {
                neo4jEdges.add(edge.id());
            }
        }
        return symmetricDiffSize(mysqlNodes, neo4jNodes) + symmetricDiffSize(mysqlEdges, neo4jEdges);
    }

    /** 路径差异：路径节点序列集合对称差 + truncated 标志不一致 */
    static int pathDiffCount(GraphPathExploreResponse mysql, GraphPathExploreResponse neo4j) {
        if (mysql == null && neo4j == null) {
            return 0;
        }
        if (mysql == null || neo4j == null) {
            return 1;
        }
        Set<String> mysqlPaths = pathKeys(mysql.paths());
        Set<String> neo4jPaths = pathKeys(neo4j.paths());
        int diff = symmetricDiffSize(mysqlPaths, neo4jPaths);
        if (mysql.truncated() != neo4j.truncated()) {
            diff++;
        }
        return diff;
    }

    private static Set<String> pathKeys(List<GraphPathResponse> paths) {
        Set<String> keys = new HashSet<>();
        if (paths == null) {
            return keys;
        }
        for (GraphPathResponse path : paths) {
            if (path == null || path.nodeIds() == null) {
                continue;
            }
            StringBuilder builder = new StringBuilder();
            for (Long id : path.nodeIds()) {
                if (builder.length() > 0) {
                    builder.append('-');
                }
                builder.append(id);
            }
            keys.add(builder.toString());
        }
        return keys;
    }

    /** 跨论文差异：分组键与（分组 + 关系 + 知识）匹配集合的对称差 */
    static int crossPaperDiffCount(CrossPaperExploreResponse mysql, CrossPaperExploreResponse neo4j) {
        if (mysql == null && neo4j == null) {
            return 0;
        }
        if (mysql == null || neo4j == null) {
            return 1;
        }
        return symmetricDiffSize(crossPaperKeys(mysql), crossPaperKeys(neo4j));
    }

    private static Set<String> crossPaperKeys(CrossPaperExploreResponse response) {
        Set<String> keys = new HashSet<>();
        if (response.groups() == null) {
            return keys;
        }
        for (CrossPaperGroupResponse group : response.groups()) {
            if (group == null) {
                continue;
            }
            keys.add("G:" + group.key());
            if (group.papers() == null) {
                continue;
            }
            for (CrossPaperItemResponse paper : group.papers()) {
                if (paper == null || paper.matches() == null) {
                    continue;
                }
                for (CrossPaperMatchResponse match : paper.matches()) {
                    if (match == null) {
                        continue;
                    }
                    keys.add("M:" + group.key() + ":" + match.relationId() + ":"
                            + match.knowledgeId() + ":" + match.paperId());
                }
            }
        }
        return keys;
    }

    private static int symmetricDiffSize(Set<?> left, Set<?> right) {
        int diff = 0;
        for (Object item : left) {
            if (!right.contains(item)) {
                diff++;
            }
        }
        for (Object item : right) {
            if (!left.contains(item)) {
                diff++;
            }
        }
        return diff;
    }

    private String rootMessage(Throwable throwable) {
        Throwable current = throwable;
        while (current instanceof CompletionException && current.getCause() != null) {
            current = current.getCause();
        }
        return current == null ? "unknown" : current.getClass().getSimpleName()
                + (current.getMessage() == null ? "" : ": " + current.getMessage());
    }

    @PreDestroy
    public void shutdown() {
        executor.shutdownNow();
    }
}
