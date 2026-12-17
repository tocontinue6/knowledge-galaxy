package com.researchos.agent.plan;

import com.researchos.agent.tool.IntentDetector;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 规则计划器：保持原有意图分支的工具顺序，并明确是否需要证据召回。
 */
class RuleAgentPlannerTest {

    private final RuleAgentPlanner planner = new RuleAgentPlanner();

    @Test
    void qaPlanShouldStartWithContextAndEndWithEvidence() {
        ToolPlan plan = planner.plan(request(IntentDetector.QA, "Transformer 有哪些改进"));

        assertThat(plan.source()).isEqualTo(RuleAgentPlanner.PLANNER);
        assertThat(plan.needEvidence()).isTrue();
        assertThat(plan.steps()).extracting(ToolPlanStep::tool)
                .containsExactly("get_project_context", "search_papers");
    }

    @Test
    void comparePlanShouldReadTwoPapers() {
        ToolPlan plan = planner.plan(request(IntentDetector.COMPARE, "比较两篇论文的方法差异"));

        List<String> tools = plan.steps().stream().map(ToolPlanStep::tool).toList();
        assertThat(tools).containsSubsequence("list_project_papers", "get_paper_detail",
                "get_paper_chunks", "get_paper_detail", "search_knowledge", "search_papers");
        assertThat(plan.steps().get(2).args()).containsEntry("paperId", RuleAgentPlanner.FIRST_PAPER_REF);
        assertThat(plan.steps().get(3).args()).containsEntry("paperId", RuleAgentPlanner.FIRST_PAPER_REF);
        assertThat(plan.steps().get(4).args()).containsEntry("paperId", RuleAgentPlanner.SECOND_PAPER_REF);
    }

    @Test
    void taskStatusPlanShouldNotRequireEvidence() {
        ToolPlan plan = planner.plan(request(IntentDetector.TASK_STATUS, "任务进度"));

        assertThat(plan.needEvidence()).isFalse();
        assertThat(plan.steps()).extracting(ToolPlanStep::tool)
                .containsExactly("get_project_context", "get_task_status");
    }

    @Test
    void safePlanShouldOnlySearchPapers() {
        ToolPlan plan = RuleAgentPlanner.safePlan("问题");

        assertThat(plan.steps()).hasSize(1);
        assertThat(plan.steps().get(0).tool()).isEqualTo("search_papers");
        assertThat(plan.needEvidence()).isTrue();
    }

    private PlanRequest request(String agentType, String query) {
        return new PlanRequest(1L, 2L, "USER", agentType, query, null);
    }
}
