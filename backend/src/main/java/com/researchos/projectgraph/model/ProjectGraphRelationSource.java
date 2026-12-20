package com.researchos.projectgraph.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 项目图谱关系来源与证据。 */
@TableName("biz_project_graph_relation_source")
public class ProjectGraphRelationSource {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    private Long relationId;
    private Long versionId;
    private Long paperId;
    private Long sourceFormalRelationId;
    private String evidenceText;
    private String evidenceNature;
    private BigDecimal confidence;
    private LocalDateTime createdAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getRelationId() { return relationId; }
    public void setRelationId(Long relationId) { this.relationId = relationId; }
    public Long getVersionId() { return versionId; }
    public void setVersionId(Long versionId) { this.versionId = versionId; }
    public Long getPaperId() { return paperId; }
    public void setPaperId(Long paperId) { this.paperId = paperId; }
    public Long getSourceFormalRelationId() { return sourceFormalRelationId; }
    public void setSourceFormalRelationId(Long sourceFormalRelationId) { this.sourceFormalRelationId = sourceFormalRelationId; }
    public String getEvidenceText() { return evidenceText; }
    public void setEvidenceText(String evidenceText) { this.evidenceText = evidenceText; }
    public String getEvidenceNature() { return evidenceNature; }
    public void setEvidenceNature(String evidenceNature) { this.evidenceNature = evidenceNature; }
    public BigDecimal getConfidence() { return confidence; }
    public void setConfidence(BigDecimal confidence) { this.confidence = confidence; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
