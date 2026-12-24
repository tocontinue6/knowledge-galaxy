package com.researchos.researchrelation;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/**
 * 一条重要研究关系：包含双方对应方法/问题、关系说明、双方原文证据与页码、置信度、证据状态与确认状态。
 */
@TableName("biz_paper_research_relation")
public class PaperResearchRelation {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    private Long analysisId;
    private Long projectId;
    private Long corePaperId;
    private Long relatedPaperId;
    /** 对应的核心论文研究主线方法节点 ID */
    private Long coreMainlineNodeId;
    /** INHERIT / IMPROVE / COMBINE / REPLACE / APPLICATION_EXTENSION / PROBLEM_EXTENSION */
    private String relationType;
    private String relationLabel;
    private String coreObject;
    private String relatedObject;
    private String explanation;
    private String coreEvidence;
    private Integer corePage;
    private String relatedEvidence;
    private Integer relatedPage;
    /** HIGH / MEDIUM / LOW */
    private String confidence;
    /** SUPPORTED / INSUFFICIENT */
    private String evidenceStatus;
    /** PENDING / CONFIRMED / REJECTED */
    private String confirmStatus;
    private Long confirmedBy;
    private LocalDateTime confirmedAt;
    private Integer sortOrder;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private Long deleted;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getAnalysisId() { return analysisId; }
    public void setAnalysisId(Long analysisId) { this.analysisId = analysisId; }
    public Long getProjectId() { return projectId; }
    public void setProjectId(Long projectId) { this.projectId = projectId; }
    public Long getCorePaperId() { return corePaperId; }
    public void setCorePaperId(Long corePaperId) { this.corePaperId = corePaperId; }
    public Long getRelatedPaperId() { return relatedPaperId; }
    public void setRelatedPaperId(Long relatedPaperId) { this.relatedPaperId = relatedPaperId; }
    public Long getCoreMainlineNodeId() { return coreMainlineNodeId; }
    public void setCoreMainlineNodeId(Long coreMainlineNodeId) { this.coreMainlineNodeId = coreMainlineNodeId; }
    public String getRelationType() { return relationType; }
    public void setRelationType(String relationType) { this.relationType = relationType; }
    public String getRelationLabel() { return relationLabel; }
    public void setRelationLabel(String relationLabel) { this.relationLabel = relationLabel; }
    public String getCoreObject() { return coreObject; }
    public void setCoreObject(String coreObject) { this.coreObject = coreObject; }
    public String getRelatedObject() { return relatedObject; }
    public void setRelatedObject(String relatedObject) { this.relatedObject = relatedObject; }
    public String getExplanation() { return explanation; }
    public void setExplanation(String explanation) { this.explanation = explanation; }
    public String getCoreEvidence() { return coreEvidence; }
    public void setCoreEvidence(String coreEvidence) { this.coreEvidence = coreEvidence; }
    public Integer getCorePage() { return corePage; }
    public void setCorePage(Integer corePage) { this.corePage = corePage; }
    public String getRelatedEvidence() { return relatedEvidence; }
    public void setRelatedEvidence(String relatedEvidence) { this.relatedEvidence = relatedEvidence; }
    public Integer getRelatedPage() { return relatedPage; }
    public void setRelatedPage(Integer relatedPage) { this.relatedPage = relatedPage; }
    public String getConfidence() { return confidence; }
    public void setConfidence(String confidence) { this.confidence = confidence; }
    public String getEvidenceStatus() { return evidenceStatus; }
    public void setEvidenceStatus(String evidenceStatus) { this.evidenceStatus = evidenceStatus; }
    public String getConfirmStatus() { return confirmStatus; }
    public void setConfirmStatus(String confirmStatus) { this.confirmStatus = confirmStatus; }
    public Long getConfirmedBy() { return confirmedBy; }
    public void setConfirmedBy(Long confirmedBy) { this.confirmedBy = confirmedBy; }
    public LocalDateTime getConfirmedAt() { return confirmedAt; }
    public void setConfirmedAt(LocalDateTime confirmedAt) { this.confirmedAt = confirmedAt; }
    public Integer getSortOrder() { return sortOrder; }
    public void setSortOrder(Integer sortOrder) { this.sortOrder = sortOrder; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
    public Long getDeleted() { return deleted; }
    public void setDeleted(Long deleted) { this.deleted = deleted; }
}
