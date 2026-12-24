package com.researchos.papergraph.mainline;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/**
 * 研究主线流程连接：FLOW（流程顺序）/ BRANCH（分支）/ MERGE（汇合）/ VERIFY（实验结果关联方法或模块）。
 */
@TableName("biz_paper_graph_mainline_edge")
public class PaperMainlineEdge {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    private Long mainlineId;
    private Long projectId;
    private Long paperId;
    private Long sourceNodeId;
    private Long targetNodeId;
    private String edgeType;
    private String label;
    private String description;
    private Long originFormalRelationId;
    private Integer needsConfirmation;
    private Integer sortOrder;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private Long createdBy;
    private Long updatedBy;
    private Integer version;
    private Long deleted;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getMainlineId() { return mainlineId; }
    public void setMainlineId(Long mainlineId) { this.mainlineId = mainlineId; }
    public Long getProjectId() { return projectId; }
    public void setProjectId(Long projectId) { this.projectId = projectId; }
    public Long getPaperId() { return paperId; }
    public void setPaperId(Long paperId) { this.paperId = paperId; }
    public Long getSourceNodeId() { return sourceNodeId; }
    public void setSourceNodeId(Long sourceNodeId) { this.sourceNodeId = sourceNodeId; }
    public Long getTargetNodeId() { return targetNodeId; }
    public void setTargetNodeId(Long targetNodeId) { this.targetNodeId = targetNodeId; }
    public String getEdgeType() { return edgeType; }
    public void setEdgeType(String edgeType) { this.edgeType = edgeType; }
    public String getLabel() { return label; }
    public void setLabel(String label) { this.label = label; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public Long getOriginFormalRelationId() { return originFormalRelationId; }
    public void setOriginFormalRelationId(Long originFormalRelationId) { this.originFormalRelationId = originFormalRelationId; }
    public Integer getNeedsConfirmation() { return needsConfirmation; }
    public void setNeedsConfirmation(Integer needsConfirmation) { this.needsConfirmation = needsConfirmation; }
    public Integer getSortOrder() { return sortOrder; }
    public void setSortOrder(Integer sortOrder) { this.sortOrder = sortOrder; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
    public Long getCreatedBy() { return createdBy; }
    public void setCreatedBy(Long createdBy) { this.createdBy = createdBy; }
    public Long getUpdatedBy() { return updatedBy; }
    public void setUpdatedBy(Long updatedBy) { this.updatedBy = updatedBy; }
    public Integer getVersion() { return version; }
    public void setVersion(Integer version) { this.version = version; }
    public Long getDeleted() { return deleted; }
    public void setDeleted(Long deleted) { this.deleted = deleted; }
}
