package com.researchos.knowledge;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 论文提及与原文证据的统一记录。
 *
 * <p>knowledgeId 非空时表示知识实体在该论文中的出现位置与原文上下文（Paper Mention）；
 * relationId 非空时表示一条知识关系的原文证据，一条关系可以对应多条证据。
 * 手工创建的知识允许 chunkId 为空（只标 paperId + 页码）。</p>
 *
 * <p>reviewStatus 为 NULL 表示历史数据未单独评估；新写入的 AI 证据默认 PENDING，
 * 人工提供的证据默认 APPROVED。节点审核通过不代表其证据自动通过。</p>
 */
@TableName("biz_knowledge_source")
public class KnowledgeSource {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    /** 关联知识实体；关系证据时为空 */
    private Long knowledgeId;
    /** 关联知识关系；实体提及或实体证据时为空 */
    private Long relationId;
    private Long paperId;
    private Long chunkId;
    private Integer pageNumber;
    /** 出现章节编号或标题 */
    private String section;
    /** 提及类型：DEFINITION / USAGE / RESULT / SUPPORT / REFUTE / CONTEXT */
    private String mentionType;
    /** 证据类型：EXPLICIT / INFERRED / RESULT / QUOTE */
    private String evidenceType;
    private String evidenceText;
    private BigDecimal confidence;
    /** NULL=未单独评估；PENDING / APPROVED / REJECTED */
    private String reviewStatus;
    private LocalDateTime createdAt;
    private Long deleted;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getKnowledgeId() {
        return knowledgeId;
    }

    public void setKnowledgeId(Long knowledgeId) {
        this.knowledgeId = knowledgeId;
    }

    public Long getRelationId() {
        return relationId;
    }

    public void setRelationId(Long relationId) {
        this.relationId = relationId;
    }

    public Long getPaperId() {
        return paperId;
    }

    public void setPaperId(Long paperId) {
        this.paperId = paperId;
    }

    public Long getChunkId() {
        return chunkId;
    }

    public void setChunkId(Long chunkId) {
        this.chunkId = chunkId;
    }

    public Integer getPageNumber() {
        return pageNumber;
    }

    public void setPageNumber(Integer pageNumber) {
        this.pageNumber = pageNumber;
    }

    public String getSection() {
        return section;
    }

    public void setSection(String section) {
        this.section = section;
    }

    public String getMentionType() {
        return mentionType;
    }

    public void setMentionType(String mentionType) {
        this.mentionType = mentionType;
    }

    public String getEvidenceType() {
        return evidenceType;
    }

    public void setEvidenceType(String evidenceType) {
        this.evidenceType = evidenceType;
    }

    public String getEvidenceText() {
        return evidenceText;
    }

    public void setEvidenceText(String evidenceText) {
        this.evidenceText = evidenceText;
    }

    public BigDecimal getConfidence() {
        return confidence;
    }

    public void setConfidence(BigDecimal confidence) {
        this.confidence = confidence;
    }

    public String getReviewStatus() {
        return reviewStatus;
    }

    public void setReviewStatus(String reviewStatus) {
        this.reviewStatus = reviewStatus;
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
