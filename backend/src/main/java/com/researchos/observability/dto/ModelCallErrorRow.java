package com.researchos.observability.dto;

/**
 * 错误码 Top 聚合投影。
 */
public class ModelCallErrorRow {

    private Integer errorCode;
    private Long calls;

    public Integer getErrorCode() {
        return errorCode;
    }

    public void setErrorCode(Integer errorCode) {
        this.errorCode = errorCode;
    }

    public Long getCalls() {
        return calls;
    }

    public void setCalls(Long calls) {
        this.calls = calls;
    }
}
