package com.researchos.observability.dto;

/**
 * 调用日志总体聚合投影：MyBatis 按别名自动映射。
 */
public class ModelCallTotalRow {

    private Long total;
    private Long successCalls;
    private Long avgLatencyMs;

    public Long getTotal() {
        return total;
    }

    public void setTotal(Long total) {
        this.total = total;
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
