package com.researchos.papergraph;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/**
 * 单篇论文知识图谱 AI 草稿。独立于旧多图谱表，重新解析只新增草稿，不覆盖旧草稿与既有数据。
 */
@TableName("biz_paper_graph_draft")
public class PaperGraphDraft {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    private Long projectId;
    private Long paperId;
    private Long taskId;
    /** GENERATING / DRAFT / FAILED */
    private String status;
    /** UNDERSTAND / EXTRACT / ASSEMBLE / RELATE / VALIDATE / COMPLETED */
    private String currentStage;
    private String modelName;
    private Long modelProfileId;
    private String understandingJson;
    private String workJson;
    private String validationJson;
    /** 是否经用户人工编辑：0=否 / 1=是 */
    private Integer editedByUser;
    private Long approvedFormalId;
    private LocalDateTime approvedAt;
    private Long approvedBy;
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

    public Long getPaperId() {
        return paperId;
    }

    public void setPaperId(Long paperId) {
        this.paperId = paperId;
    }

    public Long getTaskId() {
        return taskId;
    }

    public void setTaskId(Long taskId) {
        this.taskId = taskId;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getCurrentStage() {
        return currentStage;
    }

    public void setCurrentStage(String currentStage) {
        this.currentStage = currentStage;
    }

    public String getModelName() {
        return modelName;
    }

    public void setModelName(String modelName) {
        this.modelName = modelName;
    }

    public Long getModelProfileId() {
        return modelProfileId;
    }

    public void setModelProfileId(Long modelProfileId) {
        this.modelProfileId = modelProfileId;
    }

    public String getUnderstandingJson() {
        return understandingJson;
    }

    public void setUnderstandingJson(String understandingJson) {
        this.understandingJson = understandingJson;
    }

    public String getWorkJson() {
        return workJson;
    }

    public void setWorkJson(String workJson) {
        this.workJson = workJson;
    }

    public String getValidationJson() {
        return validationJson;
    }

    public void setValidationJson(String validationJson) {
        this.validationJson = validationJson;
    }

    public Integer getEditedByUser() {
        return editedByUser;
    }

    public void setEditedByUser(Integer editedByUser) {
        this.editedByUser = editedByUser;
    }

    public Long getApprovedFormalId() {
        return approvedFormalId;
    }

    public void setApprovedFormalId(Long approvedFormalId) {
        this.approvedFormalId = approvedFormalId;
    }

    public LocalDateTime getApprovedAt() {
        return approvedAt;
    }

    public void setApprovedAt(LocalDateTime approvedAt) {
        this.approvedAt = approvedAt;
    }

    public Long getApprovedBy() {
        return approvedBy;
    }

    public void setApprovedBy(Long approvedBy) {
        this.approvedBy = approvedBy;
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
