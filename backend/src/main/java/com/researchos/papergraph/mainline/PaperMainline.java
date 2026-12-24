package com.researchos.papergraph.mainline;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/**
 * 单篇论文研究主线（一个版本一条记录）：独立于层级图谱保存，
 * 记录生成状态、来源正式图谱版本与依据，重新生成新增版本，旧版本保留可恢复。
 */
@TableName("biz_paper_graph_mainline")
public class PaperMainline {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    private Long projectId;
    private Long paperId;
    private Integer versionNo;
    /** GENERATING / READY / FAILED / ARCHIVED */
    private String status;
    private Long sourceFormalId;
    private Integer sourceFormalRevision;
    private LocalDateTime sourceFormalUpdatedAt;
    private Long taskId;
    private String modelName;
    private Long modelProfileId;
    private String validationJson;
    private String errorMessage;
    private Integer editedByUser;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private Long createdBy;
    private Long updatedBy;
    private Integer version;
    private Long deleted;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getProjectId() { return projectId; }
    public void setProjectId(Long projectId) { this.projectId = projectId; }
    public Long getPaperId() { return paperId; }
    public void setPaperId(Long paperId) { this.paperId = paperId; }
    public Integer getVersionNo() { return versionNo; }
    public void setVersionNo(Integer versionNo) { this.versionNo = versionNo; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Long getSourceFormalId() { return sourceFormalId; }
    public void setSourceFormalId(Long sourceFormalId) { this.sourceFormalId = sourceFormalId; }
    public Integer getSourceFormalRevision() { return sourceFormalRevision; }
    public void setSourceFormalRevision(Integer sourceFormalRevision) { this.sourceFormalRevision = sourceFormalRevision; }
    public LocalDateTime getSourceFormalUpdatedAt() { return sourceFormalUpdatedAt; }
    public void setSourceFormalUpdatedAt(LocalDateTime sourceFormalUpdatedAt) { this.sourceFormalUpdatedAt = sourceFormalUpdatedAt; }
    public Long getTaskId() { return taskId; }
    public void setTaskId(Long taskId) { this.taskId = taskId; }
    public String getModelName() { return modelName; }
    public void setModelName(String modelName) { this.modelName = modelName; }
    public Long getModelProfileId() { return modelProfileId; }
    public void setModelProfileId(Long modelProfileId) { this.modelProfileId = modelProfileId; }
    public String getValidationJson() { return validationJson; }
    public void setValidationJson(String validationJson) { this.validationJson = validationJson; }
    public String getErrorMessage() { return errorMessage; }
    public void setErrorMessage(String errorMessage) { this.errorMessage = errorMessage; }
    public Integer getEditedByUser() { return editedByUser; }
    public void setEditedByUser(Integer editedByUser) { this.editedByUser = editedByUser; }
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
