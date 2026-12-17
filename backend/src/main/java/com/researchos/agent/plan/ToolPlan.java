package com.researchos.agent.plan;

import java.util.List;

/**
 * 一次运行的工具计划：意图、是否需要证据召回、有序步骤与计划来源（RULE / MODEL）。
 */
public record ToolPlan(String intent, boolean needEvidence, List<ToolPlanStep> steps, String source) {

    public ToolPlan {
        steps = steps == null ? List.of() : List.copyOf(steps);
        source = source == null || source.isBlank() ? "RULE" : source;
    }
}
