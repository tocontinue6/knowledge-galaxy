package com.researchos.projectgraph.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/** 项目图谱构建版本。 */
@TableName("biz_project_graph_version")
public class ProjectGraphVersion {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    private Long graphId;
    private Long projectId;
    private Integer versionNo;
    private Long baseVersionId;
    /** FULL / INCREMENTAL（预留） */
    private String buildType;
    /** DRAFT / PUBLISHED / ARCHIVED / FAILED */
    private String status;
    private Integer sourcePaperCount;
    private Integer nodeCount;
    private Integer relationCount;
    private String buildConfig;
    private String errorMessage;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private Long createdBy;
    private Long updatedBy;
    private Long publishedBy;
    private LocalDateTime publishedAt;
    private Integer version;
    private Long deleted;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getGraphId() { return graphId; }
    public void setGraphId(Long graphId) { this.graphId = graphId; }
    public Long getProjectId() { return projectId; }
    public void setProjectId(Long projectId) { this.projectId = projectId; }
    public Integer getVersionNo() { return versionNo; }
    public void setVersionNo(Integer versionNo) { this.versionNo = versionNo; }
    public Long getBaseVersionId() { return baseVersionId; }
    public void setBaseVersionId(Long baseVersionId) { this.baseVersionId = baseVersionId; }
    public String getBuildType() { return buildType; }
    public void setBuildType(String buildType) { this.buildType = buildType; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Integer getSourcePaperCount() { return sourcePaperCount; }
    public void setSourcePaperCount(Integer sourcePaperCount) { this.sourcePaperCount = sourcePaperCount; }
    public Integer getNodeCount() { return nodeCount; }
    public void setNodeCount(Integer nodeCount) { this.nodeCount = nodeCount; }
    public Integer getRelationCount() { return relationCount; }
    public void setRelationCount(Integer relationCount) { this.relationCount = relationCount; }
    public String getBuildConfig() { return buildConfig; }
    public void setBuildConfig(String buildConfig) { this.buildConfig = buildConfig; }
    public String getErrorMessage() { return errorMessage; }
    public void setErrorMessage(String errorMessage) { this.errorMessage = errorMessage; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
    public Long getCreatedBy() { return createdBy; }
    public void setCreatedBy(Long createdBy) { this.createdBy = createdBy; }
    public Long getUpdatedBy() { return updatedBy; }
    public void setUpdatedBy(Long updatedBy) { this.updatedBy = updatedBy; }
    public Long getPublishedBy() { return publishedBy; }
    public void setPublishedBy(Long publishedBy) { this.publishedBy = publishedBy; }
    public LocalDateTime getPublishedAt() { return publishedAt; }
    public void setPublishedAt(LocalDateTime publishedAt) { this.publishedAt = publishedAt; }
    public Integer getVersion() { return version; }
    public void setVersion(Integer version) { this.version = version; }
    public Long getDeleted() { return deleted; }
    public void setDeleted(Long deleted) { this.deleted = deleted; }
}
