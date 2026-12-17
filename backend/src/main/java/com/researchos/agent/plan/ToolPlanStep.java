package com.researchos.agent.plan;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 单个工具调用步骤：工具名、参数与选择理由。
 * 参数值可以是具体值，也可以是运行期占位符（如 $firstPaperId），由执行器按上下文解析。
 */
public record ToolPlanStep(String tool, Map<String, Object> args, String reason) {

    public ToolPlanStep {
        args = args == null ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(args));
        reason = reason == null ? "" : reason;
    }
}
