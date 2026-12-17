package com.researchos.agent.plan;

import com.researchos.agent.tool.AgentTool;
import com.researchos.agent.tool.ToolParam;
import com.researchos.agent.tool.ToolRegistry;
import com.researchos.common.util.JsonUtils;
import com.researchos.model.ModelClient;
import com.researchos.model.PromptTemplates;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 模型计划器：把工具清单与问句交给模型，要求输出严格 JSON 计划；只做解析，不做校验与重试。
 * 解析失败返回 null，由协调器决定是否重试或回退规则计划。
 */
@Component
public class ModelAgentPlanner {

    private final PromptTemplates promptTemplates;
    private final ToolRegistry toolRegistry;

    public ModelAgentPlanner(PromptTemplates promptTemplates, ToolRegistry toolRegistry) {
        this.promptTemplates = promptTemplates;
        this.toolRegistry = toolRegistry;
    }

    public Planned plan(PlanRequest request, ModelClient client) {
        String userPrompt = buildPrompt(request);
        String raw = client.complete(promptTemplates.planner(), userPrompt);
        return new Planned(parse(raw), userPrompt.length(), raw == null ? 0 : raw.length());
    }

    private String buildPrompt(PlanRequest request) {
        StringBuilder builder = new StringBuilder();
        builder.append("用户问题：").append(safe(request.query())).append("\n");
        builder.append("意图提示：").append(safe(request.agentType())).append("\n\n");
        builder.append("可选工具（只能使用下列名称）：\n");
        for (AgentTool tool : toolRegistry.tools()) {
            builder.append("- ").append(tool.name()).append("｜").append(tool.label())
                    .append("｜").append(tool.description());
            if (!tool.params().isEmpty()) {
                builder.append("｜参数：");
                List<String> params = new ArrayList<>();
                for (ToolParam param : tool.params()) {
                    params.add(describe(param));
                }
                builder.append(String.join("，", params));
            }
            builder.append('\n');
        }
        return builder.toString();
    }

    private String describe(ToolParam param) {
        StringBuilder builder = new StringBuilder(param.name()).append("(");
        builder.append(switch (param.type()) {
            case STRING -> "字符串";
            case INTEGER -> "整数";
            case BOOLEAN -> "布尔";
        });
        builder.append(param.required() ? "，必填" : "，可选");
        if (param.min() != null && param.max() != null) {
            builder.append("，").append(param.min()).append("-").append(param.max());
        }
        if (param.maxLength() != null) {
            builder.append("，≤").append(param.maxLength()).append("字");
        }
        return builder.append(")").toString();
    }

    private ToolPlan parse(String raw) {
        if (raw == null) {
            return null;
        }
        int start = raw.indexOf('{');
        int end = raw.lastIndexOf('}');
        if (start < 0 || end <= start) {
            return null;
        }
        Map<?, ?> parsed;
        try {
            parsed = JsonUtils.fromJson(raw.substring(start, end + 1), Map.class);
        } catch (RuntimeException ex) {
            return null;
        }
        if (parsed == null || !(parsed.get("steps") instanceof List<?> nodes) || nodes.isEmpty()) {
            return null;
        }
        List<ToolPlanStep> steps = new ArrayList<>();
        for (Object node : nodes) {
            if (!(node instanceof Map<?, ?> map)) {
                continue;
            }
            String tool = stringValue(map.get("tool"));
            if (tool == null) {
                continue;
            }
            steps.add(new ToolPlanStep(tool, args(map.get("args")), stringValue(map.get("reason"))));
        }
        if (steps.isEmpty()) {
            return null;
        }
        String intent = stringValue(parsed.get("intent"));
        boolean needEvidence = parsed.get("needEvidence") == null
                || Boolean.parseBoolean(String.valueOf(parsed.get("needEvidence")));
        return new ToolPlan(intent == null ? "QA" : intent, needEvidence, steps, "MODEL");
    }

    private Map<String, Object> args(Object value) {
        if (!(value instanceof Map<?, ?> map)) {
            return Map.of();
        }
        Map<String, Object> result = new LinkedHashMap<>();
        map.forEach((key, item) -> {
            if (key != null && item != null) {
                result.put(String.valueOf(key), item);
            }
        });
        return result;
    }

    private String stringValue(Object value) {
        if (value == null) {
            return null;
        }
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? null : text;
    }

    private String safe(String value) {
        return value == null ? "" : value;
    }

    /** 计划结果：计划本身与本次调用的字符数（用于用量记账） */
    public record Planned(ToolPlan plan, int promptChars, int completionChars) {
    }
}
