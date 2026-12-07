package com.researchos.agent.tool;

import java.util.Map;
import java.util.function.BiFunction;

/**
 * 工具定义。write=true 表示会产生副作用，requiresConfirmation=true 时必须由用户确认后才执行。
 */
public record AgentTool(String name, String label, String description, boolean write,
                        boolean requiresConfirmation,
                        BiFunction<ToolContext, Map<String, Object>, ToolResult> executor) {
}
