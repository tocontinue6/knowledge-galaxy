package com.researchos.papergraph;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/**
 * 单篇论文图谱修改记录：草稿编辑、整图审核通过、正式图谱自动保存均记录操作人、
 * 时间、变更摘要与必要的变更前后快照。
 */
@TableName("biz_paper_graph_change_log")
public class PaperGraphChangeLog {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    private Long projectId;
    private Long paperId;
    private Long draftId;
    private Long formalId;
    /** 研究主线 ID（研究主线编辑或重新生成时非空） */
    private Long mainlineId;
    /** DRAFT / FORMAL / MAINLINE */
    private String targetScope;
    /** GRAPH / NODE / RELATION / EVIDENCE */
    private String targetType;
    private Long targetId;
    /** CREATE / UPDATE / DELETE / APPROVE */
    private String action;
    private String summary;
    private String beforeJson;
    private String afterJson;
    private Long actorId;
    private LocalDateTime createdAt;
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

    public Long getDraftId() {
        return draftId;
    }

    public void setDraftId(Long draftId) {
        this.draftId = draftId;
    }

    public Long getFormalId() {
        return formalId;
    }

    public void setFormalId(Long formalId) {
        this.formalId = formalId;
    }

    public Long getMainlineId() { return mainlineId; }
    public void setMainlineId(Long mainlineId) { this.mainlineId = mainlineId; }
    public String getTargetScope() {
        return targetScope;
    }

    public void setTargetScope(String targetScope) {
        this.targetScope = targetScope;
    }

    public String getTargetType() {
        return targetType;
    }

    public void setTargetType(String targetType) {
        this.targetType = targetType;
    }

    public Long getTargetId() {
        return targetId;
    }

    public void setTargetId(Long targetId) {
        this.targetId = targetId;
    }

    public String getAction() {
        return action;
    }

    public void setAction(String action) {
        this.action = action;
    }

    public String getSummary() {
        return summary;
    }

    public void setSummary(String summary) {
        this.summary = summary;
    }

    public String getBeforeJson() {
        return beforeJson;
    }

    public void setBeforeJson(String beforeJson) {
        this.beforeJson = beforeJson;
    }

    public String getAfterJson() {
        return afterJson;
    }

    public void setAfterJson(String afterJson) {
        this.afterJson = afterJson;
    }

    public Long getActorId() {
        return actorId;
    }

    public void setActorId(Long actorId) {
        this.actorId = actorId;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public Long getDeleted() {
        return deleted;
    }

    public void setDeleted(Long deleted) {
        this.deleted = deleted;
    }
}
