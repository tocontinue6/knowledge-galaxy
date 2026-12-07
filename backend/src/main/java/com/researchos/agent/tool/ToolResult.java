package com.researchos.agent.tool;

import java.util.Map;

/**
 * 工具执行结果：summary 用于落库与前端展示，data 供编排器内部使用。
 */
public record ToolResult(Map<String, Object> summary, Map<String, Object> data, String error) {

    public static ToolResult ok(Map<String, Object> summary) {
        return new ToolResult(summary, Map.of(), null);
    }

    public static ToolResult ok(Map<String, Object> summary, Map<String, Object> data) {
        return new ToolResult(summary, data == null ? Map.of() : data, null);
    }

    public static ToolResult fail(String error) {
        return new ToolResult(Map.of("error", error == null ? "执行失败" : error), Map.of(), error);
    }
}
