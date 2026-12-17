package com.researchos.agent.plan;

import com.researchos.agent.tool.AgentTool;
import com.researchos.agent.tool.ToolParam;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 计划校验：白名单、步数、重复调用、写工具位置与参数类型。
 * 运行期占位符（以 $ 开头）跳过类型校验，由执行器解析后再调用工具。
 */
@Component
public class ToolPlanValidator {

    private static final String PLACEHOLDER_PREFIX = "$";
    private static final String EVIDENCE_TOOL = "search_papers";

    public List<String> validate(ToolPlan plan, Collection<AgentTool> tools, int maxSteps) {
        List<String> problems = new ArrayList<>();
        if (plan == null || plan.steps().isEmpty()) {
            problems.add("工具计划为空");
            return problems;
        }
        if (plan.steps().size() > maxSteps) {
            problems.add("步骤数超过上限：" + plan.steps().size() + "/" + maxSteps);
        }
        Map<String, AgentTool> byName = new HashMap<>();
        for (AgentTool tool : tools) {
            byName.put(tool.name(), tool);
        }
        Map<String, Integer> calls = new HashMap<>();
        for (int index = 0; index < plan.steps().size(); index++) {
            ToolPlanStep step = plan.steps().get(index);
            if (step == null || step.tool() == null || step.tool().isBlank()) {
                problems.add("第 " + (index + 1) + " 步缺少工具名");
                continue;
            }
            AgentTool tool = byName.get(step.tool());
            if (tool == null) {
                problems.add("未知工具：" + step.tool());
                continue;
            }
            int count = calls.merge(step.tool(), 1, Integer::sum);
            if (count > tool.maxCallsPerRun()) {
                problems.add("工具调用次数超限：" + step.tool());
            }
            if (tool.write() && index != plan.steps().size() - 1) {
                problems.add("写工具必须是最后一步：" + step.tool());
            }
            validateArgs(tool, step, index, problems);
        }
        if (plan.needEvidence() && !calls.containsKey(EVIDENCE_TOOL)) {
            problems.add("缺少证据召回步骤：" + EVIDENCE_TOOL);
        }
        return problems;
    }

    private void validateArgs(AgentTool tool, ToolPlanStep step, int index, List<String> problems) {
        for (ToolParam param : tool.params()) {
            Object value = step.args().get(param.name());
            if (value == null) {
                if (param.required()) {
                    problems.add("第 " + (index + 1) + " 步缺少参数：" + param.name());
                }
                continue;
            }
            if (value instanceof String text && text.startsWith(PLACEHOLDER_PREFIX)) {
                continue;
            }
            switch (param.type()) {
                case STRING -> {
                    if (!(value instanceof String text)) {
                        problems.add("参数类型应为字符串：" + param.name());
                    } else if (param.maxLength() != null && text.length() > param.maxLength()) {
                        problems.add("参数超长：" + param.name());
                    }
                }
                case INTEGER -> {
                    Integer number = toInteger(value);
                    if (number == null) {
                        problems.add("参数类型应为整数：" + param.name());
                    } else if ((param.min() != null && number < param.min())
                            || (param.max() != null && number > param.max())) {
                        problems.add("参数越界：" + param.name());
                    }
                }
                case BOOLEAN -> {
                    if (!(value instanceof Boolean) && !isBooleanText(value)) {
                        problems.add("参数类型应为布尔值：" + param.name());
                    }
                }
            }
            if (!param.allowedValues().isEmpty()) {
                String text = String.valueOf(value).toUpperCase(Locale.ROOT);
                boolean allowed = param.allowedValues().stream()
                        .anyMatch(item -> item.equalsIgnoreCase(text));
                if (!allowed) {
                    problems.add("参数取值不在允许范围：" + param.name());
                }
            }
        }
    }

    private Integer toInteger(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return Integer.parseInt(text.trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private boolean isBooleanText(Object value) {
        return value instanceof String text
                && ("true".equalsIgnoreCase(text.trim()) || "false".equalsIgnoreCase(text.trim()));
    }
}
