package com.researchos.literature;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/**
 * 文献结构化摘要。同一文献同类型按 version 递增保留历史，最新一条生效。
 * content 为 JSON 文本，与 MySQL JSON 列对应。
 */
@TableName("biz_paper_summary")
public class PaperSummary {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    private Long paperId;
    private String summaryType;
    private String content;
    private String modelName;
    /** 生成摘要使用的模型档案，NULL=平台默认；参与同参数缓存判定 */
    private Long modelProfileId;
    private Integer version;
    private String status;
    /** 生成时的项目术语表版本，用于同参数缓存判定 */
    private Integer glossaryVersion;
    private LocalDateTime createdAt;
    private Long createdBy;
    private Long deleted;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getPaperId() {
        return paperId;
    }

    public void setPaperId(Long paperId) {
        this.paperId = paperId;
    }

    public String getSummaryType() {
        return summaryType;
    }

    public void setSummaryType(String summaryType) {
        this.summaryType = summaryType;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }

    public String getModelName() {
        return modelName;
    }

    public void setModelName(String modelName) {
        this.modelName = modelName;
    }

    public Long getModelProfileId() {
        return modelProfileId;
    }

    public void setModelProfileId(Long modelProfileId) {
        this.modelProfileId = modelProfileId;
    }

    public Integer getVersion() {
        return version;
    }

    public void setVersion(Integer version) {
        this.version = version;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public Integer getGlossaryVersion() {
        return glossaryVersion;
    }

    public void setGlossaryVersion(Integer glossaryVersion) {
        this.glossaryVersion = glossaryVersion;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public Long getCreatedBy() {
        return createdBy;
    }

    public void setCreatedBy(Long createdBy) {
        this.createdBy = createdBy;
    }

    public Long getDeleted() {
        return deleted;
    }

    public void setDeleted(Long deleted) {
        this.deleted = deleted;
    }
}
