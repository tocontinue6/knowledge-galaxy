package com.researchos.graph.router;

import com.researchos.graph.projection.GraphRouteLog;
import com.researchos.graph.projection.mapper.GraphRouteLogMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 图查询路由日志：应用日志 + 路由日志表（只追加），写入失败不阻断查询。
 * Shadow 差异由异步对比完成后按日志 ID 回填 shadow_diff_count。
 */
@Component
public class GraphRouteLogger {

    private static final Logger log = LoggerFactory.getLogger(GraphRouteLogger.class);

    private final GraphRouteLogMapper routeLogMapper;

    public GraphRouteLogger(GraphRouteLogMapper routeLogMapper) {
        this.routeLogMapper = routeLogMapper;
    }

    /** 写入路由日志，返回日志 ID；写入失败返回 null */
    public Long log(Long projectId, String queryType, String requestedMode, String actualEngine,
                    boolean fallback, String fallbackReason, long durationMs,
                    int resultNodes, int resultEdges) {
        log.debug("图查询路由 projectId={} queryType={} requestedMode={} engine={} fallback={} "
                        + "reason={} durationMs={} nodes={} edges={}",
                projectId, queryType, requestedMode, actualEngine, fallback, fallbackReason,
                durationMs, resultNodes, resultEdges);
        try {
            GraphRouteLog row = new GraphRouteLog();
            row.setProjectId(projectId);
            row.setQueryType(queryType);
            row.setRequestedMode(requestedMode);
            row.setActualEngine(actualEngine);
            row.setFallback(fallback ? 1 : 0);
            row.setFallbackReason(fallbackReason);
            row.setDurationMs((int) Math.min(durationMs, Integer.MAX_VALUE));
            row.setResultNodes(resultNodes);
            row.setResultEdges(resultEdges);
            routeLogMapper.insert(row);
            return row.getId();
        } catch (RuntimeException ex) {
            log.warn("图查询路由日志写入失败 projectId={} cause={}", projectId, ex.getMessage());
            return null;
        }
    }

    /** Shadow 对比完成后回填差异数量 */
    public void updateShadowDiff(Long logId, int diffCount) {
        if (logId == null) {
            return;
        }
        try {
            GraphRouteLog patch = new GraphRouteLog();
            patch.setId(logId);
            patch.setShadowDiffCount(diffCount);
            routeLogMapper.updateById(patch);
        } catch (RuntimeException ex) {
            log.warn("Shadow 差异回填路由日志失败 logId={} cause={}", logId, ex.getMessage());
        }
    }
}
