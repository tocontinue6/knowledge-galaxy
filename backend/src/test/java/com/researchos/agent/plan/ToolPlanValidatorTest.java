package com.researchos.agent.plan;

import com.researchos.agent.tool.AgentTool;
import com.researchos.agent.tool.ToolParam;
import com.researchos.agent.tool.ToolResult;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 工具计划校验：白名单、参数类型与范围、写工具位置、调用次数与证据步骤。
 */
class ToolPlanValidatorTest {

    private final ToolPlanValidator validator = new ToolPlanValidator();

    @Test
    void validPlanShouldPass() {
        ToolPlan plan = new ToolPlan("QA", true, List.of(
                step("search_papers", map("query", "Transformer")),
                step("create_knowledge_draft", map("reason", "保存"))), "RULE");

        assertThat(validator.validate(plan, tools(), 6)).isEmpty();
    }

    @Test
    void unknownToolShouldBeRejected() {
        ToolPlan plan = new ToolPlan("QA", true, List.of(
                step("graph_query", map()), step("search_papers", map("query", "x"))), "MODEL");

        assertThat(validator.validate(plan, tools(), 6))
                .anyMatch(problem -> problem.contains("未知工具"));
    }

    @Test
    void missingRequiredParamShouldBeRejected() {
        ToolPlan plan = new ToolPlan("QA", true, List.of(step("search_papers", map())), "MODEL");

        assertThat(validator.validate(plan, tools(), 6))
                .anyMatch(problem -> problem.contains("缺少参数：query"));
    }

    @Test
    void integerOutOfRangeShouldBeRejected() {
        ToolPlan plan = new ToolPlan("QA", true,
                List.of(step("search_papers", map("query", "x", "paperId", 999))), "MODEL");

        assertThat(validator.validate(plan, tools(), 6))
                .anyMatch(problem -> problem.contains("参数越界：paperId"));
    }

    @Test
    void writeToolMustBeLast() {
        ToolPlan plan = new ToolPlan("KNOWLEDGE_WRITE", true, List.of(
                step("create_knowledge_draft", map("reason", "保存")),
                step("search_papers", map("query", "x"))), "RULE");

        assertThat(validator.validate(plan, tools(), 6))
                .anyMatch(problem -> problem.contains("写工具必须是最后一步"));
    }

    @Test
    void duplicateCallBeyondLimitShouldBeRejected() {
        ToolPlan plan = new ToolPlan("QA", true, List.of(
                step("search_papers", map("query", "a")),
                step("search_papers", map("query", "b")),
                step("search_papers", map("query", "c"))), "MODEL");

        assertThat(validator.validate(plan, tools(), 6))
                .anyMatch(problem -> problem.contains("工具调用次数超限：search_papers"));
    }

    @Test
    void missingEvidenceStepShouldBeRejectedWhenNeedEvidence() {
        ToolPlan plan = new ToolPlan("TASK_STATUS", true,
                List.of(step("get_task_status", map())), "MODEL");

        assertThat(validator.validate(plan, tools(), 6))
                .anyMatch(problem -> problem.contains("缺少证据召回步骤"));
    }

    @Test
    void placeholderShouldSkipTypeCheck() {
        ToolPlan plan = new ToolPlan("LITERATURE_ANALYSIS", true, List.of(
                step("search_papers", map("query", "x", "paperId", RuleAgentPlanner.FIRST_PAPER_REF))),
                "RULE");

        assertThat(validator.validate(plan, tools(), 6)).isEmpty();
    }

    private List<AgentTool> tools() {
        return List.of(
                new AgentTool("search_papers", "证据检索", "检索", false, false,
                        List.of(ToolParam.text("query", true, 500, "检索词"),
                                ToolParam.number("paperId", false, 1, 100, "文献编号")), 2,
                        (context, args) -> ToolResult.ok(Map.of())),
                new AgentTool("get_task_status", "任务状态", "查询", false, false,
                        (context, args) -> ToolResult.ok(Map.of())),
                new AgentTool("create_knowledge_draft", "创建草稿", "写", true, true,
                        List.of(ToolParam.text("reason", false, 200, "原因")), 1,
                        (context, args) -> ToolResult.ok(Map.of())));
    }

    private ToolPlanStep step(String tool, Map<String, Object> args) {
        return new ToolPlanStep(tool, args, "");
    }

    private Map<String, Object> map(Object... pairs) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (int index = 0; index + 1 < pairs.length; index += 2) {
            result.put(String.valueOf(pairs[index]), pairs[index + 1]);
        }
        return result;
    }
}
