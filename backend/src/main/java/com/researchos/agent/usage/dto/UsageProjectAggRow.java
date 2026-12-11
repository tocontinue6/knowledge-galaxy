package com.researchos.agent.usage.dto;

/**
 * 按项目聚合的用量投影：由 RunUsageMapper 手写 SQL 填充，字段与别名一一对应。
 */
public class UsageProjectAggRow {

    private Long projectId;
    private String projectName;
    private Long runs;
    private Long totalTokens;
    private Long costMicros;

    public Long getProjectId() {
        return projectId;
    }

    public void setProjectId(Long projectId) {
        this.projectId = projectId;
    }

    public String getProjectName() {
        return projectName;
    }

    public void setProjectName(String projectName) {
        this.projectName = projectName;
    }

    public Long getRuns() {
        return runs;
    }

    public void setRuns(Long runs) {
        this.runs = runs;
    }

    public Long getTotalTokens() {
        return totalTokens;
    }

    public void setTotalTokens(Long totalTokens) {
        this.totalTokens = totalTokens;
    }

    public Long getCostMicros() {
        return costMicros;
    }

    public void setCostMicros(Long costMicros) {
        this.costMicros = costMicros;
    }
}
