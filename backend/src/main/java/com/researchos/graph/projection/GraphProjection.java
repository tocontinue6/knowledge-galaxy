package com.researchos.graph.projection;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/**
 * 项目图谱投影状态记录。每个项目一行（deleted=0 唯一），路由判定与回填进度的事实源。
 */
@TableName("biz_graph_projection")
public class GraphProjection {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    private Long projectId;
    private String status;
    private Long backfillTaskId;
    private Long checkpointEventId;
    private Integer totalNodes;
    private Integer processedNodes;
    private Integer totalRelations;
    private Integer processedRelations;
    private Integer pendingEvents;
    private Integer failedEvents;
    private LocalDateTime lastSyncedAt;
    private LocalDateTime lastReconciledAt;
    private Integer lastReconcileDiff;
    private LocalDateTime readyAt;
    private String degradedReason;
    private String errorMessage;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private Long createdBy;
    private Long updatedBy;
    private Integer version;
    private Long deleted;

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

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public Long getBackfillTaskId() {
        return backfillTaskId;
    }

    public void setBackfillTaskId(Long backfillTaskId) {
        this.backfillTaskId = backfillTaskId;
    }

    public Long getCheckpointEventId() {
        return checkpointEventId;
    }

    public void setCheckpointEventId(Long checkpointEventId) {
        this.checkpointEventId = checkpointEventId;
    }

    public Integer getTotalNodes() {
        return totalNodes;
    }

    public void setTotalNodes(Integer totalNodes) {
        this.totalNodes = totalNodes;
    }

    public Integer getProcessedNodes() {
        return processedNodes;
    }

    public void setProcessedNodes(Integer processedNodes) {
        this.processedNodes = processedNodes;
    }

    public Integer getTotalRelations() {
        return totalRelations;
    }

    public void setTotalRelations(Integer totalRelations) {
        this.totalRelations = totalRelations;
    }

    public Integer getProcessedRelations() {
        return processedRelations;
    }

    public void setProcessedRelations(Integer processedRelations) {
        this.processedRelations = processedRelations;
    }

    public Integer getPendingEvents() {
        return pendingEvents;
    }

    public void setPendingEvents(Integer pendingEvents) {
        this.pendingEvents = pendingEvents;
    }

    public Integer getFailedEvents() {
        return failedEvents;
    }

    public void setFailedEvents(Integer failedEvents) {
        this.failedEvents = failedEvents;
    }

    public LocalDateTime getLastSyncedAt() {
        return lastSyncedAt;
    }

    public void setLastSyncedAt(LocalDateTime lastSyncedAt) {
        this.lastSyncedAt = lastSyncedAt;
    }

    public LocalDateTime getLastReconciledAt() {
        return lastReconciledAt;
    }

    public void setLastReconciledAt(LocalDateTime lastReconciledAt) {
        this.lastReconciledAt = lastReconciledAt;
    }

    public Integer getLastReconcileDiff() {
        return lastReconcileDiff;
    }

    public void setLastReconcileDiff(Integer lastReconcileDiff) {
        this.lastReconcileDiff = lastReconcileDiff;
    }

    public LocalDateTime getReadyAt() {
        return readyAt;
    }

    public void setReadyAt(LocalDateTime readyAt) {
        this.readyAt = readyAt;
    }

    public String getDegradedReason() {
        return degradedReason;
    }

    public void setDegradedReason(String degradedReason) {
        this.degradedReason = degradedReason;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public void setErrorMessage(String errorMessage) {
        this.errorMessage = errorMessage;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(LocalDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }

    public Long getCreatedBy() {
        return createdBy;
    }

    public void setCreatedBy(Long createdBy) {
        this.createdBy = createdBy;
    }

    public Long getUpdatedBy() {
        return updatedBy;
    }

    public void setUpdatedBy(Long updatedBy) {
        this.updatedBy = updatedBy;
    }

    public Integer getVersion() {
        return version;
    }

    public void setVersion(Integer version) {
        this.version = version;
    }

    public Long getDeleted() {
        return deleted;
    }

    public void setDeleted(Long deleted) {
        this.deleted = deleted;
    }
}
