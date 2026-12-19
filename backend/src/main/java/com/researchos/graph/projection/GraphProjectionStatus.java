package com.researchos.graph.projection;

/**
 * 项目图谱投影状态：只有 READY 才允许路由到 Neo4j，其余状态一律走 MySQL。
 */
public enum GraphProjectionStatus {
    NOT_INITIALIZED,
    BACKFILLING,
    CATCHING_UP,
    READY,
    DEGRADED,
    REBUILDING,
    FAILED;

    public static GraphProjectionStatus parse(String value) {
        if (value == null || value.isBlank()) {
            return NOT_INITIALIZED;
        }
        try {
            return valueOf(value.trim().toUpperCase());
        } catch (IllegalArgumentException ex) {
            return NOT_INITIALIZED;
        }
    }
}
