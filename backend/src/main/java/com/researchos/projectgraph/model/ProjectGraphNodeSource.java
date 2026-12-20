package com.researchos.projectgraph.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/** 项目图谱节点来源（追溯到论文与单篇正式图谱节点）。 */
@TableName("biz_project_graph_node_source")
public class ProjectGraphNodeSource {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    private Long nodeId;
    private Long versionId;
    private Long paperId;
    private Long sourceFormalNodeId;
    private LocalDateTime createdAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getNodeId() { return nodeId; }
    public void setNodeId(Long nodeId) { this.nodeId = nodeId; }
    public Long getVersionId() { return versionId; }
    public void setVersionId(Long versionId) { this.versionId = versionId; }
    public Long getPaperId() { return paperId; }
    public void setPaperId(Long paperId) { this.paperId = paperId; }
    public Long getSourceFormalNodeId() { return sourceFormalNodeId; }
    public void setSourceFormalNodeId(Long sourceFormalNodeId) { this.sourceFormalNodeId = sourceFormalNodeId; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
