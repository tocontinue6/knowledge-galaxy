package com.researchos.agent.plan;

import com.researchos.agent.tool.IntentDetector;
import com.researchos.agent.tool.ToolRegistry;
import com.researchos.model.ModelClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 计划协调器：优先让模型在白名单内给出计划，失败时回退规则计划。
 *
 * <p>回退条件：计划器关闭、离线 Mock、调用异常、解析失败、校验失败、同步调用耗时超限。
 * 不额外引入线程池做强制超时，而是在调用返回后按耗时判定，避免并发与事务边界复杂化。</p>
 */
@Service
public class AgentPlanCoordinator {

    private static final Logger log = LoggerFactory.getLogger(AgentPlanCoordinator.class);
    /** 模型偶尔会把提示词里的占位词当成检索词，统一替换为真实问句 */
    private static final Set<String> QUERY_PLACEHOLDERS = Set.of(
            "用户问题关键词", "用户问题", "问题关键词", "query", "question");

    private final RuleAgentPlanner rulePlanner;
    private final ModelAgentPlanner modelPlanner;
    private final ToolPlanValidator validator;
    private final ToolRegistry toolRegistry;
    private final PlannerProperties properties;

    public AgentPlanCoordinator(RuleAgentPlanner rulePlanner, ModelAgentPlanner modelPlanner,
                                ToolPlanValidator validator, ToolRegistry toolRegistry,
                                PlannerProperties properties) {
        this.rulePlanner = rulePlanner;
        this.modelPlanner = modelPlanner;
        this.validator = validator;
        this.toolRegistry = toolRegistry;
        this.properties = properties;
    }

    public Outcome plan(PlanRequest request, ModelClient client, boolean offline) {
        if (!properties.isEnabled() || offline || client == null) {
            return new Outcome(rulePlanner.plan(request), false, 0, 0);
        }
        // 文献对比/分析需要确定的文献顺序与分块，模型无法可靠给出文献 ID，统一走规则计划
        if (IntentDetector.COMPARE.equals(request.agentType())
                || IntentDetector.LITERATURE_ANALYSIS.equals(request.agentType())) {
            return new Outcome(rulePlanner.plan(request), false, 0, 0);
        }
        long startedAt = System.currentTimeMillis();
        int promptChars = 0;
        int completionChars = 0;
        for (int attempt = 0; attempt <= Math.max(0, properties.getMaxRetry()); attempt++) {
            try {
                ModelAgentPlanner.Planned planned = modelPlanner.plan(request, client);
                promptChars = planned.promptChars();
                completionChars = planned.completionChars();
                if (System.currentTimeMillis() - startedAt > properties.getTimeoutMs()) {
                    log.warn("工具计划耗时超限，回退规则计划 elapsed={}ms",
                            System.currentTimeMillis() - startedAt);
                    break;
                }
                if (planned.plan() == null) {
                    log.warn("工具计划解析失败 attempt={}", attempt + 1);
                    continue;
                }
                ToolPlan normalized = normalizeQuery(planned.plan(), request.query());
                List<String> problems = validator.validate(normalized, toolRegistry.tools(),
                        properties.getMaxSteps());
                if (problems.isEmpty()) {
                    return new Outcome(normalized, false, promptChars, completionChars);
                }
                log.warn("工具计划校验失败 attempt={} problems={}", attempt + 1, problems);
            } catch (RuntimeException ex) {
                log.warn("工具计划调用失败 attempt={} cause={}", attempt + 1, ex.getMessage());
            }
        }
        return new Outcome(rulePlanner.plan(request), true, promptChars, completionChars);
    }

    /** 检索类工具的 query 若是模板占位词或为空，替换成真实问句 */
    private ToolPlan normalizeQuery(ToolPlan plan, String query) {
        if (query == null || query.isBlank()) {
            return plan;
        }
        List<ToolPlanStep> steps = new ArrayList<>();
        for (ToolPlanStep step : plan.steps()) {
            Object value = step.args().get("query");
            boolean placeholder = value == null
                    || (value instanceof String text && QUERY_PLACEHOLDERS.contains(text.trim()));
            if (!placeholder) {
                steps.add(step);
                continue;
            }
            Map<String, Object> args = new LinkedHashMap<>(step.args());
            args.put("query", query);
            steps.add(new ToolPlanStep(step.tool(), args, step.reason()));
        }
        return new ToolPlan(plan.intent(), plan.needEvidence(), steps, plan.source());
    }

    /**
     * 计划结果。degraded=true 表示模型计划失败后回退到规则计划，用于事件与排查。
     */
    public record Outcome(ToolPlan plan, boolean degraded, int promptChars, int completionChars) {
    }
}
