package com.researchos.agent.usage;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/**
 * 模型运行用量：平台额度与 BYOK 共用一张表，用 bill_source 区分计费来源。
 * 只追加，不更新、不软删除，因此没有 updated_at/version/deleted。
 */
@TableName("biz_run_usage")
public class RunUsage {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    private Long runId;
    private Long taskId;
    private Long userId;
    /** 所属项目：用于按项目统计，未绑定项目为空 */
    private Long projectId;
    private Long modelProfileId;
    private String billSource;
    /** 账单倍率快照，万分比；历史行为 10000（1 倍） */
    private Integer multiplierBp;
    private String modelName;
    /** 1=本次用量由主模型失败自动回退平台产生 */
    private Integer fallback;
    private String action;
    private Integer promptTokens;
    private Integer completionTokens;
    private Long costMicros;
    private LocalDateTime createdAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getRunId() {
        return runId;
    }

    public void setRunId(Long runId) {
        this.runId = runId;
    }

    public Long getTaskId() {
        return taskId;
    }

    public void setTaskId(Long taskId) {
        this.taskId = taskId;
    }

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    public Long getProjectId() {
        return projectId;
    }

    public void setProjectId(Long projectId) {
        this.projectId = projectId;
    }

    public Long getModelProfileId() {
        return modelProfileId;
    }

    public void setModelProfileId(Long modelProfileId) {
        this.modelProfileId = modelProfileId;
    }

    public String getBillSource() {
        return billSource;
    }

    public void setBillSource(String billSource) {
        this.billSource = billSource;
    }

    public String getModelName() {
        return modelName;
    }

    public Integer getMultiplierBp() {
        return multiplierBp;
    }

    public void setMultiplierBp(Integer multiplierBp) {
        this.multiplierBp = multiplierBp;
    }

    public void setModelName(String modelName) {
        this.modelName = modelName;
    }

    public Integer getFallback() {
        return fallback;
    }

    public void setFallback(Integer fallback) {
        this.fallback = fallback;
    }

    public String getAction() {
        return action;
    }

    public void setAction(String action) {
        this.action = action;
    }

    public Integer getPromptTokens() {
        return promptTokens;
    }

    public void setPromptTokens(Integer promptTokens) {
        this.promptTokens = promptTokens;
    }

    public Integer getCompletionTokens() {
        return completionTokens;
    }

    public void setCompletionTokens(Integer completionTokens) {
        this.completionTokens = completionTokens;
    }

    public Long getCostMicros() {
        return costMicros;
    }

    public void setCostMicros(Long costMicros) {
        this.costMicros = costMicros;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }
}
