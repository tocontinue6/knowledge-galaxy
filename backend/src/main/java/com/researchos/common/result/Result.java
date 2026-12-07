package com.researchos.common.result;

import com.researchos.common.util.TraceIdHolder;

/**
 * 统一响应体：{ code, message, data, traceId }。
 * code=200 表示成功；HTTP 状态码由异常处理器单独设置。
 */
public class Result<T> {

    private int code;
    private String message;
    private T data;
    private String traceId;

    public Result() {
    }

    private Result(int code, String message, T data) {
        this.code = code;
        this.message = message;
        this.data = data;
        this.traceId = TraceIdHolder.get();
    }

    public static <T> Result<T> success(T data) {
        return new Result<>(ResultCode.OK.getCode(), ResultCode.OK.getMessage(), data);
    }

    public static Result<Void> success() {
        return new Result<>(ResultCode.OK.getCode(), ResultCode.OK.getMessage(), null);
    }

    public static <T> Result<T> failure(ResultCode resultCode, String message) {
        String text = (message == null || message.isBlank()) ? resultCode.getMessage() : message;
        return new Result<>(resultCode.getCode(), text, null);
    }

    public static <T> Result<T> failure(ResultCode resultCode) {
        return new Result<>(resultCode.getCode(), resultCode.getMessage(), null);
    }

    public int getCode() {
        return code;
    }

    public void setCode(int code) {
        this.code = code;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }

    public T getData() {
        return data;
    }

    public void setData(T data) {
        this.data = data;
    }

    public String getTraceId() {
        return traceId;
    }

    public void setTraceId(String traceId) {
        this.traceId = traceId;
    }
}
