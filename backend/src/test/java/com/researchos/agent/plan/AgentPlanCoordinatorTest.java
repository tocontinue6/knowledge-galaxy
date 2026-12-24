package com.researchos.agent.plan;

import com.researchos.agent.tool.GraphToolset;
import com.researchos.agent.tool.IntentDetector;
import com.researchos.agent.tool.ToolRegistry;
import com.researchos.model.ModelClient;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 计划协调：开关、离线、解析失败、校验失败与耗时超限时回退规则计划。
 */
class AgentPlanCoordinatorTest {

    private final RuleAgentPlanner rulePlanner = new RuleAgentPlanner();
    private final ModelAgentPlanner modelPlanner = mock(ModelAgentPlanner.class);
    private final PlannerProperties properties = new PlannerProperties();
    private final ToolRegistry toolRegistry = new ToolRegistry(null, null, null, null, null, null,
            new GraphToolset(null, null, null, null, null), null, null, null);
    private final AgentPlanCoordinator coordinator = new AgentPlanCoordinator(rulePlanner,
            modelPlanner, new ToolPlanValidator(), toolRegistry, properties);
    private final ModelClient client = mock(ModelClient.class);
    private final PlanRequest request = new PlanRequest(1L, 2L, "USER", "QA", "问题", null);

    @Test
    void disabledPlannerShouldUseRulePlan() {
        properties.setEnabled(false);

        AgentPlanCoordinator.Outcome outcome = coordinator.plan(request, client, false);

        assertThat(outcome.plan().source()).isEqualTo("RULE");
        assertThat(outcome.degraded()).isFalse();
        verify(modelPlanner, never()).plan(any(), any());
    }

    @Test
    void offlineModelShouldUseRulePlan() {
        AgentPlanCoordinator.Outcome outcome = coordinator.plan(request, client, true);

        assertThat(outcome.plan().source()).isEqualTo("RULE");
        assertThat(outcome.degraded()).isFalse();
        verify(modelPlanner, never()).plan(any(), any());
    }

    @Test
    void validModelPlanShouldBeAccepted() {
        when(modelPlanner.plan(any(), any())).thenReturn(
                new ModelAgentPlanner.Planned(modelPlan("search_papers"), 120, 30));

        AgentPlanCoordinator.Outcome outcome = coordinator.plan(request, client, false);

        assertThat(outcome.plan().source()).isEqualTo("MODEL");
        assertThat(outcome.degraded()).isFalse();
        assertThat(outcome.promptChars()).isEqualTo(120);
        assertThat(outcome.completionChars()).isEqualTo(30);
    }

    @Test
    void invalidJsonShouldFallBackToRule() {
        when(modelPlanner.plan(any(), any())).thenReturn(
                new ModelAgentPlanner.Planned(null, 100, 10));

        AgentPlanCoordinator.Outcome outcome = coordinator.plan(request, client, false);

        assertThat(outcome.plan().source()).isEqualTo("RULE");
        assertThat(outcome.degraded()).isTrue();
        assertThat(outcome.promptChars()).isEqualTo(100);
    }

    @Test
    void unknownToolShouldFallBackToRule() {
        when(modelPlanner.plan(any(), any())).thenReturn(
                new ModelAgentPlanner.Planned(modelPlan("graph_query"), 100, 10));

        AgentPlanCoordinator.Outcome outcome = coordinator.plan(request, client, false);

        assertThat(outcome.plan().source()).isEqualTo("RULE");
        assertThat(outcome.degraded()).isTrue();
    }

    @Test
    void slowPlannerShouldFallBackToRule() {
        properties.setTimeoutMs(1);
        when(modelPlanner.plan(any(), any())).thenAnswer(invocation -> {
            Thread.sleep(10);
            return new ModelAgentPlanner.Planned(modelPlan("search_papers"), 100, 10);
        });

        AgentPlanCoordinator.Outcome outcome = coordinator.plan(request, client, false);

        assertThat(outcome.plan().source()).isEqualTo("RULE");
        assertThat(outcome.degraded()).isTrue();
    }

    @Test
    void compareIntentShouldUseRulePlanWithoutModelCall() {
        PlanRequest compare = new PlanRequest(1L, 2L, "USER", IntentDetector.COMPARE,
                "比较两篇论文的方法", null);

        AgentPlanCoordinator.Outcome outcome = coordinator.plan(compare, client, false);

        assertThat(outcome.plan().source()).isEqualTo("RULE");
        assertThat(outcome.degraded()).isFalse();
        assertThat(outcome.plan().steps()).extracting(ToolPlanStep::tool)
                .contains("list_project_papers");
        verify(modelPlanner, never()).plan(any(), any());
    }

    private ToolPlan modelPlan(String tool) {
        return new ToolPlan("QA", true,
                List.of(new ToolPlanStep(tool, Map.of("query", "问题"), "召回证据")), "MODEL");
    }
}
