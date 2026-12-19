package com.researchos.graph;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 知识关系（知识图谱的边）。AI 推荐的关系默认 PENDING，人工创建默认 APPROVED，
 * 只有 APPROVED 的边参与正式图谱展示与关系检索。
 */
@TableName("biz_knowledge_relation")
public class KnowledgeRelation {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    private Long projectId;
    private Long sourceKnowledgeId;
    private Long targetKnowledgeId;
    private String relationType;
    /** 关系模型：CONTROLLED=新版受控语义关联，LEGACY=旧多图谱关系（仅兼容保留） */
    private String relationModel;
    /** 关系类别：HIERARCHY / SEMANTIC / LEGACY（旧记录） */
    private String relationKind;
    private String label;
    private String description;
    private String sourceType;
    private String reviewStatus;
    private BigDecimal confidence;
    private Long paperId;
    private String evidenceText;
    /** 证据所在物理页码 */
    private Integer evidencePage;
    /** 证据所在原文块 ID */
    private Long evidenceChunkId;
    /** EXPLICIT=原文明确陈述，INFERRED=AI 归纳推断 */
    private String judgmentType;
    private Long reviewedBy;
    private LocalDateTime reviewedAt;
    private String reviewNote;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private Long createdBy;
    private Long updatedBy;
    private Integer version;
    /** 图谱投影版本，每次投影相关写入同事务自增 */
    private Long projectionVersion;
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

    public Long getSourceKnowledgeId() {
        return sourceKnowledgeId;
    }

    public void setSourceKnowledgeId(Long sourceKnowledgeId) {
        this.sourceKnowledgeId = sourceKnowledgeId;
    }

    public Long getTargetKnowledgeId() {
        return targetKnowledgeId;
    }

    public void setTargetKnowledgeId(Long targetKnowledgeId) {
        this.targetKnowledgeId = targetKnowledgeId;
    }

    public String getRelationType() {
        return relationType;
    }

    public void setRelationType(String relationType) {
        this.relationType = relationType;
    }

    public String getRelationModel() {
        return relationModel;
    }

    public void setRelationModel(String relationModel) {
        this.relationModel = relationModel;
    }

    public String getRelationKind() {
        return relationKind;
    }

    public void setRelationKind(String relationKind) {
        this.relationKind = relationKind;
    }

    public String getLabel() {
        return label;
    }

    public void setLabel(String label) {
        this.label = label;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getSourceType() {
        return sourceType;
    }

    public void setSourceType(String sourceType) {
        this.sourceType = sourceType;
    }

    public String getReviewStatus() {
        return reviewStatus;
    }

    public void setReviewStatus(String reviewStatus) {
        this.reviewStatus = reviewStatus;
    }

    public BigDecimal getConfidence() {
        return confidence;
    }

    public void setConfidence(BigDecimal confidence) {
        this.confidence = confidence;
    }

    public Long getPaperId() {
        return paperId;
    }

    public void setPaperId(Long paperId) {
        this.paperId = paperId;
    }

    public String getEvidenceText() {
        return evidenceText;
    }

    public void setEvidenceText(String evidenceText) {
        this.evidenceText = evidenceText;
    }

    public Integer getEvidencePage() {
        return evidencePage;
    }

    public void setEvidencePage(Integer evidencePage) {
        this.evidencePage = evidencePage;
    }

    public Long getEvidenceChunkId() {
        return evidenceChunkId;
    }

    public void setEvidenceChunkId(Long evidenceChunkId) {
        this.evidenceChunkId = evidenceChunkId;
    }

    public String getJudgmentType() {
        return judgmentType;
    }

    public void setJudgmentType(String judgmentType) {
        this.judgmentType = judgmentType;
    }

    public Long getReviewedBy() {
        return reviewedBy;
    }

    public void setReviewedBy(Long reviewedBy) {
        this.reviewedBy = reviewedBy;
    }

    public LocalDateTime getReviewedAt() {
        return reviewedAt;
    }

    public void setReviewedAt(LocalDateTime reviewedAt) {
        this.reviewedAt = reviewedAt;
    }

    public String getReviewNote() {
        return reviewNote;
    }

    public void setReviewNote(String reviewNote) {
        this.reviewNote = reviewNote;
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

    public Long getProjectionVersion() {
        return projectionVersion;
    }

    public void setProjectionVersion(Long projectionVersion) {
        this.projectionVersion = projectionVersion;
    }

    public Long getDeleted() {
        return deleted;
    }

    public void setDeleted(Long deleted) {
        this.deleted = deleted;
    }
}
