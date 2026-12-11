package com.researchos.observability.dto;

/**
 * 用户侧模型状态投影：最近 N 小时的调用量、成功率与平均延迟。
 */
public class ModelStatusRow {

    private String modelName;
    private Long modelProfileId;
    private Long calls;
    private Long successCalls;
    private Long avgLatencyMs;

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

    public Long getCalls() {
        return calls;
    }

    public void setCalls(Long calls) {
        this.calls = calls;
    }

    public Long getSuccessCalls() {
        return successCalls;
    }

    public void setSuccessCalls(Long successCalls) {
        this.successCalls = successCalls;
    }

    public Long getAvgLatencyMs() {
        return avgLatencyMs;
    }

    public void setAvgLatencyMs(Long avgLatencyMs) {
        this.avgLatencyMs = avgLatencyMs;
    }
}
