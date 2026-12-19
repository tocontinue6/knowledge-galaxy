package com.researchos.knowledge;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 知识条目。必属单一项目；review_status=PENDING 的候选知识不进入检索范围，
 * 只有 APPROVED 才是发布层（L4）内容。
 */
@TableName("biz_knowledge_item")
public class KnowledgeItem {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    private Long projectId;
    private String title;
    /** 别名或标准名称：同一实体在不同论文中的规范化写法 */
    private String alias;
    private String content;
    private String knowledgeType;
    private String researchField;
    private String sourceType;
    private String reviewStatus;
    private BigDecimal confidence;
    private String tags;
    /** 标题归一化哈希，仅用于去重预筛；不单独作为合并依据 */
    private String dedupKey;
    /** 疑似/确认重复时指向项目内已有知识 */
    private Long duplicateOfId;
    /** NULL=未评估，UNIQUE=独立，POSSIBLE_DUP=疑似重复，CONFIRMED_DUP=确认重复，MERGED=已人工合并 */
    private String dedupStatus;
    /** 合并快照：移动到主节点的来源证据 ID 与被隐藏的关系 ID，用于撤销 */
    private String dedupMergeMeta;
    private Long reviewedBy;
    private LocalDateTime reviewedAt;
    private String reviewNote;
    private Integer correctedFlag;
    private Long correctedBy;
    private LocalDateTime correctedAt;
    private String correctionNote;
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

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getAlias() {
        return alias;
    }

    public void setAlias(String alias) {
        this.alias = alias;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }

    public String getKnowledgeType() {
        return knowledgeType;
    }

    public void setKnowledgeType(String knowledgeType) {
        this.knowledgeType = knowledgeType;
    }

    public String getResearchField() {
        return researchField;
    }

    public void setResearchField(String researchField) {
        this.researchField = researchField;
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

    public String getTags() {
        return tags;
    }

    public void setTags(String tags) {
        this.tags = tags;
    }

    public String getDedupKey() {
        return dedupKey;
    }

    public void setDedupKey(String dedupKey) {
        this.dedupKey = dedupKey;
    }

    public Long getDuplicateOfId() {
        return duplicateOfId;
    }

    public void setDuplicateOfId(Long duplicateOfId) {
        this.duplicateOfId = duplicateOfId;
    }

    public String getDedupStatus() {
        return dedupStatus;
    }

    public void setDedupStatus(String dedupStatus) {
        this.dedupStatus = dedupStatus;
    }

    public String getDedupMergeMeta() {
        return dedupMergeMeta;
    }

    public void setDedupMergeMeta(String dedupMergeMeta) {
        this.dedupMergeMeta = dedupMergeMeta;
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

    public Integer getCorrectedFlag() {
        return correctedFlag;
    }

    public void setCorrectedFlag(Integer correctedFlag) {
        this.correctedFlag = correctedFlag;
    }

    public Long getCorrectedBy() {
        return correctedBy;
    }

    public void setCorrectedBy(Long correctedBy) {
        this.correctedBy = correctedBy;
    }

    public LocalDateTime getCorrectedAt() {
        return correctedAt;
    }

    public void setCorrectedAt(LocalDateTime correctedAt) {
        this.correctedAt = correctedAt;
    }

    public String getCorrectionNote() {
        return correctionNote;
    }

    public void setCorrectionNote(String correctionNote) {
        this.correctionNote = correctionNote;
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
