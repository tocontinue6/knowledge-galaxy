package com.researchos.projectgraph.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/** 项目图谱新增论文更新建议。 */
@TableName("biz_project_graph_update_suggestion")
public class ProjectGraphUpdateSuggestion {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    private Long graphId;
    private Long projectId;
    private Long basedVersionId;
    private String newPaperIds;
    private Integer matchedEntityCount;
    private Integer newEntityCount;
    private Integer newRelationCount;
    /** UPDATE_AVAILABLE / DISMISSED */
    private String status;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getGraphId() { return graphId; }
    public void setGraphId(Long graphId) { this.graphId = graphId; }
    public Long getProjectId() { return projectId; }
    public void setProjectId(Long projectId) { this.projectId = projectId; }
    public Long getBasedVersionId() { return basedVersionId; }
    public void setBasedVersionId(Long basedVersionId) { this.basedVersionId = basedVersionId; }
    public String getNewPaperIds() { return newPaperIds; }
    public void setNewPaperIds(String newPaperIds) { this.newPaperIds = newPaperIds; }
    public Integer getMatchedEntityCount() { return matchedEntityCount; }
    public void setMatchedEntityCount(Integer matchedEntityCount) { this.matchedEntityCount = matchedEntityCount; }
    public Integer getNewEntityCount() { return newEntityCount; }
    public void setNewEntityCount(Integer newEntityCount) { this.newEntityCount = newEntityCount; }
    public Integer getNewRelationCount() { return newRelationCount; }
    public void setNewRelationCount(Integer newRelationCount) { this.newRelationCount = newRelationCount; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
