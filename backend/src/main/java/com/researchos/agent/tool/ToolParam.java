package com.researchos.agent.tool;

import java.util.List;

/**
 * 工具参数声明：由服务端生成并注入 Planner 提示词，执行前仍按此声明二次校验。
 * 只支持标量参数，避免模型输出嵌套结构难以校验。
 */
public record ToolParam(String name, Type type, boolean required, String description,
                        Integer min, Integer max, Integer maxLength, List<String> allowedValues) {

    public enum Type {
        STRING, INTEGER, BOOLEAN
    }

    public ToolParam {
        allowedValues = allowedValues == null ? List.of() : List.copyOf(allowedValues);
    }

    public static ToolParam text(String name, boolean required, int maxLength, String description) {
        return new ToolParam(name, Type.STRING, required, description, null, null, maxLength, List.of());
    }

    public static ToolParam number(String name, boolean required, int min, int max, String description) {
        return new ToolParam(name, Type.INTEGER, required, description, min, max, null, List.of());
    }

    public static ToolParam flag(String name, boolean required, String description) {
        return new ToolParam(name, Type.BOOLEAN, required, description, null, null, null, List.of());
    }
}
