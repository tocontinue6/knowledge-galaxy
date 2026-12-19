package com.researchos.papergraph;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/**
 * 正式图谱证据：绑定正式节点或正式关系，区分直接证据/推理证据及段落/图/表/公式。
 */
@TableName("biz_paper_graph_formal_evidence")
public class PaperGraphFormalEvidence {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    private Long formalId;
    private Long projectId;
    private Long paperId;
    private Long originEvidenceId;
    private Long nodeId;
    private Long relationId;
    private String evidenceNature;
    private String sourceKind;
    private Long chunkId;
    private Integer pageNumber;
    private String section;
    private String evidenceText;
    private String reasoning;
    private String evidenceLevel;
    private Integer needsConfirmation;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private Long updatedBy;
    private Integer version;
    private Long deleted;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getFormalId() {
        return formalId;
    }

    public void setFormalId(Long formalId) {
        this.formalId = formalId;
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

    public Long getOriginEvidenceId() {
        return originEvidenceId;
    }

    public void setOriginEvidenceId(Long originEvidenceId) {
        this.originEvidenceId = originEvidenceId;
    }

    public Long getNodeId() {
        return nodeId;
    }

    public void setNodeId(Long nodeId) {
        this.nodeId = nodeId;
    }

    public Long getRelationId() {
        return relationId;
    }

    public void setRelationId(Long relationId) {
        this.relationId = relationId;
    }

    public String getEvidenceNature() {
        return evidenceNature;
    }

    public void setEvidenceNature(String evidenceNature) {
        this.evidenceNature = evidenceNature;
    }

    public String getSourceKind() {
        return sourceKind;
    }

    public void setSourceKind(String sourceKind) {
        this.sourceKind = sourceKind;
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

    public String getEvidenceText() {
        return evidenceText;
    }

    public void setEvidenceText(String evidenceText) {
        this.evidenceText = evidenceText;
    }

    public String getReasoning() {
        return reasoning;
    }

    public void setReasoning(String reasoning) {
        this.reasoning = reasoning;
    }

    public String getEvidenceLevel() {
        return evidenceLevel;
    }

    public void setEvidenceLevel(String evidenceLevel) {
        this.evidenceLevel = evidenceLevel;
    }

    public Integer getNeedsConfirmation() {
        return needsConfirmation;
    }

    public void setNeedsConfirmation(Integer needsConfirmation) {
        this.needsConfirmation = needsConfirmation;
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
