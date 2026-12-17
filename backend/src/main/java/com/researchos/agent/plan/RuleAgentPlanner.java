package com.researchos.agent.plan;

import com.researchos.agent.tool.IntentDetector;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 规则计划器：把原有固定工具链显式化为计划，供编排器统一执行。
 * 文献相关步骤使用 $firstPaperId / $secondPaperId 占位，执行时按 list_project_papers 的结果解析。
 */
@Component
public class RuleAgentPlanner {

    public static final String PLANNER = "RULE";
    public static final String FIRST_PAPER_REF = "$firstPaperId";
    public static final String SECOND_PAPER_REF = "$secondPaperId";

    public ToolPlan plan(PlanRequest request) {
        String agentType = request.agentType() == null ? IntentDetector.QA : request.agentType();
        String query = request.query() == null ? "" : request.query();
        List<ToolPlanStep> steps = new ArrayList<>();
        steps.add(step("get_project_context", args(), "读取项目背景与资料规模"));
        switch (agentType) {
            case IntentDetector.TASK_STATUS -> {
                steps.add(step("get_task_status", args(), "查询最近任务进度"));
                return new ToolPlan(agentType, false, steps, PLANNER);
            }
            case IntentDetector.LITERATURE_ANALYSIS -> addPaperSteps(steps, query, false);
            case IntentDetector.COMPARE -> addPaperSteps(steps, query, true);
            default -> steps.add(step("search_papers", args("query", query), "召回原文与已审核知识"));
        }
        return new ToolPlan(agentType, true, steps, PLANNER);
    }

    private void addPaperSteps(List<ToolPlanStep> steps, String query, boolean compare) {
        steps.add(step("list_project_papers", args(), "列出项目文献"));
        steps.add(step("get_paper_detail", args("paperId", FIRST_PAPER_REF), "读取首篇文献元数据"));
        steps.add(step("get_paper_chunks", args("paperId", FIRST_PAPER_REF), "读取首篇文献分块"));
        if (compare) {
            steps.add(step("get_paper_detail", args("paperId", SECOND_PAPER_REF), "读取第二篇文献元数据"));
        }
        steps.add(step("search_knowledge", args("query", query, "limit", 5), "召回相关已审核知识"));
        steps.add(step("search_papers", args("query", query), "召回原文与已审核知识"));
    }

    /** 计划校验失败时的最小安全计划：只做证据召回 */
    public static ToolPlan safePlan(String query) {
        return new ToolPlan(IntentDetector.QA, true,
                List.of(step("search_papers", args("query", query == null ? "" : query), "召回证据")),
                PLANNER);
    }

    private static ToolPlanStep step(String tool, Map<String, Object> args, String reason) {
        return new ToolPlanStep(tool, args, reason);
    }

    private static Map<String, Object> args(Object... pairs) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (int index = 0; index + 1 < pairs.length; index += 2) {
            result.put(String.valueOf(pairs[index]), pairs[index + 1]);
        }
        return result;
    }
}
