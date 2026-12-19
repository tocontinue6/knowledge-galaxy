package com.researchos.graph.projection;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/**
 * 图查询路由与回退日志（只追加）。
 */
@TableName("biz_graph_route_log")
public class GraphRouteLog {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    private Long projectId;
    private String queryType;
    private String requestedMode;
    private String actualEngine;
    private Integer fallback;
    private String fallbackReason;
    private Integer durationMs;
    private Integer resultNodes;
    private Integer resultEdges;
    private Integer shadowDiffCount;
    private LocalDateTime createdAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getProjectId() {
        return projectId;
    }

    public void setProjectId(Long projectId) {
        this.projectId = projectId;
    }

    public String getQueryType() {
        return queryType;
    }

    public void setQueryType(String queryType) {
        this.queryType = queryType;
    }

    public String getRequestedMode() {
        return requestedMode;
    }

    public void setRequestedMode(String requestedMode) {
        this.requestedMode = requestedMode;
    }

    public String getActualEngine() {
        return actualEngine;
    }

    public void setActualEngine(String actualEngine) {
        this.actualEngine = actualEngine;
    }

    public Integer getFallback() {
        return fallback;
    }

    public void setFallback(Integer fallback) {
        this.fallback = fallback;
    }

    public String getFallbackReason() {
        return fallbackReason;
    }

    public void setFallbackReason(String fallbackReason) {
        this.fallbackReason = fallbackReason;
    }

    public Integer getDurationMs() {
        return durationMs;
    }

    public void setDurationMs(Integer durationMs) {
        this.durationMs = durationMs;
    }

    public Integer getResultNodes() {
        return resultNodes;
    }

    public void setResultNodes(Integer resultNodes) {
        this.resultNodes = resultNodes;
    }

    public Integer getResultEdges() {
        return resultEdges;
    }

    public void setResultEdges(Integer resultEdges) {
        this.resultEdges = resultEdges;
    }

    public Integer getShadowDiffCount() {
        return shadowDiffCount;
    }

    public void setShadowDiffCount(Integer shadowDiffCount) {
        this.shadowDiffCount = shadowDiffCount;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }
}
