package com.researchos.researchrelation;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/**
 * 核心论文 ↔ 关联论文的重要研究关系分析记录（按版本保留历史）。
 */
@TableName("biz_paper_relation_analysis")
public class PaperRelationAnalysis {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    private Long projectId;
    private Long corePaperId;
    private Long relatedPaperId;
    private Long sourceReferenceId;
    private Integer relationVersion;
    /** RELATION_FOUND / NO_RELATION / UNCERTAIN / FAILED */
    private String status;
    private String summary;
    private String errorMessage;
    private String inputFingerprint;
    private Long coreMainlineId;
    private Integer coreMainlineVersion;
    private Long coreBasicExtractionId;
    private Long relatedBasicExtractionId;
    private String modelName;
    private Long modelProfileId;
    private Long taskId;
    private LocalDateTime analyzedAt;
    /** 0 否 1 是 */
    private Integer stale;
    private String staleReason;
    private LocalDateTime staleAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private Long createdBy;
    private Long updatedBy;
    private Long deleted;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getProjectId() { return projectId; }
    public void setProjectId(Long projectId) { this.projectId = projectId; }
    public Long getCorePaperId() { return corePaperId; }
    public void setCorePaperId(Long corePaperId) { this.corePaperId = corePaperId; }
    public Long getRelatedPaperId() { return relatedPaperId; }
    public void setRelatedPaperId(Long relatedPaperId) { this.relatedPaperId = relatedPaperId; }
    public Long getSourceReferenceId() { return sourceReferenceId; }
    public void setSourceReferenceId(Long sourceReferenceId) { this.sourceReferenceId = sourceReferenceId; }
    public Integer getRelationVersion() { return relationVersion; }
    public void setRelationVersion(Integer relationVersion) { this.relationVersion = relationVersion; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getSummary() { return summary; }
    public void setSummary(String summary) { this.summary = summary; }
    public String getErrorMessage() { return errorMessage; }
    public void setErrorMessage(String errorMessage) { this.errorMessage = errorMessage; }
    public String getInputFingerprint() { return inputFingerprint; }
    public void setInputFingerprint(String inputFingerprint) { this.inputFingerprint = inputFingerprint; }
    public Long getCoreMainlineId() { return coreMainlineId; }
    public void setCoreMainlineId(Long coreMainlineId) { this.coreMainlineId = coreMainlineId; }
    public Integer getCoreMainlineVersion() { return coreMainlineVersion; }
    public void setCoreMainlineVersion(Integer coreMainlineVersion) { this.coreMainlineVersion = coreMainlineVersion; }
    public Long getCoreBasicExtractionId() { return coreBasicExtractionId; }
    public void setCoreBasicExtractionId(Long coreBasicExtractionId) { this.coreBasicExtractionId = coreBasicExtractionId; }
    public Long getRelatedBasicExtractionId() { return relatedBasicExtractionId; }
    public void setRelatedBasicExtractionId(Long relatedBasicExtractionId) { this.relatedBasicExtractionId = relatedBasicExtractionId; }
    public String getModelName() { return modelName; }
    public void setModelName(String modelName) { this.modelName = modelName; }
    public Long getModelProfileId() { return modelProfileId; }
    public void setModelProfileId(Long modelProfileId) { this.modelProfileId = modelProfileId; }
    public Long getTaskId() { return taskId; }
    public void setTaskId(Long taskId) { this.taskId = taskId; }
    public LocalDateTime getAnalyzedAt() { return analyzedAt; }
    public void setAnalyzedAt(LocalDateTime analyzedAt) { this.analyzedAt = analyzedAt; }
    public Integer getStale() { return stale; }
    public void setStale(Integer stale) { this.stale = stale; }
    public String getStaleReason() { return staleReason; }
    public void setStaleReason(String staleReason) { this.staleReason = staleReason; }
    public LocalDateTime getStaleAt() { return staleAt; }
    public void setStaleAt(LocalDateTime staleAt) { this.staleAt = staleAt; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
    public Long getCreatedBy() { return createdBy; }
    public void setCreatedBy(Long createdBy) { this.createdBy = createdBy; }
    public Long getUpdatedBy() { return updatedBy; }
    public void setUpdatedBy(Long updatedBy) { this.updatedBy = updatedBy; }
    public Long getDeleted() { return deleted; }
    public void setDeleted(Long deleted) { this.deleted = deleted; }
}
