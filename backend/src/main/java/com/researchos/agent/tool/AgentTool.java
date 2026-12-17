package com.researchos.agent.tool;

import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;

/**
 * 工具定义。write=true 表示会产生副作用，requiresConfirmation=true 时必须由用户确认后才执行。
 * params 声明参数类型与范围，供计划校验与后续模型选工具使用；maxCallsPerRun 限制单次运行内的调用次数。
 */
public record AgentTool(String name, String label, String description, boolean write,
                        boolean requiresConfirmation, List<ToolParam> params, int maxCallsPerRun,
                        BiFunction<ToolContext, Map<String, Object>, ToolResult> executor) {

    public AgentTool {
        params = params == null ? List.of() : List.copyOf(params);
        maxCallsPerRun = Math.max(1, maxCallsPerRun);
    }

    /** 无参数工具 */
    public AgentTool(String name, String label, String description, boolean write,
                     boolean requiresConfirmation,
                     BiFunction<ToolContext, Map<String, Object>, ToolResult> executor) {
        this(name, label, description, write, requiresConfirmation, List.of(), 1, executor);
    }
}
