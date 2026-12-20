package com.researchos.projectgraph.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/** 项目图谱版本来源论文。 */
@TableName("biz_project_graph_version_paper")
public class ProjectGraphVersionPaper {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    private Long versionId;
    private Long paperId;
    private Long formalId;
    private Integer formalRevision;
    private LocalDateTime createdAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getVersionId() { return versionId; }
    public void setVersionId(Long versionId) { this.versionId = versionId; }
    public Long getPaperId() { return paperId; }
    public void setPaperId(Long paperId) { this.paperId = paperId; }
    public Long getFormalId() { return formalId; }
    public void setFormalId(Long formalId) { this.formalId = formalId; }
    public Integer getFormalRevision() { return formalRevision; }
    public void setFormalRevision(Integer formalRevision) { this.formalRevision = formalRevision; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
