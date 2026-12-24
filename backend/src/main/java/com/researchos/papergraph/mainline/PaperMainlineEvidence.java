package com.researchos.papergraph.mainline;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/**
 * 研究主线证据：优先引用现有正式图谱证据（formalEvidenceId），
 * 仅在缺失阶段补充原文分析时保存补充摘录并经真实分块/页面匹配；未命中时页码为空并标记待确认。
 */
@TableName("biz_paper_graph_mainline_evidence")
public class PaperMainlineEvidence {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    private Long mainlineId;
    private Long projectId;
    private Long paperId;
    private Long nodeId;
    private Long edgeId;
    private Long formalEvidenceId;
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
    private Long deleted;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getMainlineId() { return mainlineId; }
    public void setMainlineId(Long mainlineId) { this.mainlineId = mainlineId; }
    public Long getProjectId() { return projectId; }
    public void setProjectId(Long projectId) { this.projectId = projectId; }
    public Long getPaperId() { return paperId; }
    public void setPaperId(Long paperId) { this.paperId = paperId; }
    public Long getNodeId() { return nodeId; }
    public void setNodeId(Long nodeId) { this.nodeId = nodeId; }
    public Long getEdgeId() { return edgeId; }
    public void setEdgeId(Long edgeId) { this.edgeId = edgeId; }
    public Long getFormalEvidenceId() { return formalEvidenceId; }
    public void setFormalEvidenceId(Long formalEvidenceId) { this.formalEvidenceId = formalEvidenceId; }
    public String getEvidenceNature() { return evidenceNature; }
    public void setEvidenceNature(String evidenceNature) { this.evidenceNature = evidenceNature; }
    public String getSourceKind() { return sourceKind; }
    public void setSourceKind(String sourceKind) { this.sourceKind = sourceKind; }
    public Long getChunkId() { return chunkId; }
    public void setChunkId(Long chunkId) { this.chunkId = chunkId; }
    public Integer getPageNumber() { return pageNumber; }
    public void setPageNumber(Integer pageNumber) { this.pageNumber = pageNumber; }
    public String getSection() { return section; }
    public void setSection(String section) { this.section = section; }
    public String getEvidenceText() { return evidenceText; }
    public void setEvidenceText(String evidenceText) { this.evidenceText = evidenceText; }
    public String getReasoning() { return reasoning; }
    public void setReasoning(String reasoning) { this.reasoning = reasoning; }
    public String getEvidenceLevel() { return evidenceLevel; }
    public void setEvidenceLevel(String evidenceLevel) { this.evidenceLevel = evidenceLevel; }
    public Integer getNeedsConfirmation() { return needsConfirmation; }
    public void setNeedsConfirmation(Integer needsConfirmation) { this.needsConfirmation = needsConfirmation; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public Long getDeleted() { return deleted; }
    public void setDeleted(Long deleted) { this.deleted = deleted; }
}
