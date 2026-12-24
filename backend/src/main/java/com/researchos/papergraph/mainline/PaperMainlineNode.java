package com.researchos.papergraph.mainline;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/**
 * 研究主线流程节点：属于固定五阶段之一，可引用现有正式图谱节点作为来源，
 * 不复制层级图谱知识库；方法节点携带方法标记（已有方法/本文改进/本文创新/组合应用/待确认）。
 */
@TableName("biz_paper_graph_mainline_node")
public class PaperMainlineNode {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    private Long mainlineId;
    private Long projectId;
    private Long paperId;
    /** PROBLEM / METHOD / EXPERIMENT_DESIGN / RESULT / CONCLUSION */
    private String stage;
    private String title;
    private String summary;
    private String content;
    /** EXISTING / IMPROVED / INNOVATIVE / COMBINED / UNCONFIRMED */
    private String methodMark;
    private String methodMarkReason;
    private Long originFormalNodeId;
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
    public String getStage() { return stage; }
    public void setStage(String stage) { this.stage = stage; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getSummary() { return summary; }
    public void setSummary(String summary) { this.summary = summary; }
    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }
    public String getMethodMark() { return methodMark; }
    public void setMethodMark(String methodMark) { this.methodMark = methodMark; }
    public String getMethodMarkReason() { return methodMarkReason; }
    public void setMethodMarkReason(String methodMarkReason) { this.methodMarkReason = methodMarkReason; }
    public Long getOriginFormalNodeId() { return originFormalNodeId; }
    public void setOriginFormalNodeId(Long originFormalNodeId) { this.originFormalNodeId = originFormalNodeId; }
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
