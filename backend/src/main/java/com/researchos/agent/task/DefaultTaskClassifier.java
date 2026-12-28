package com.researchos.agent.task;

import com.researchos.agent.tool.IntentDetector;
import com.researchos.common.util.JsonUtils;
import com.researchos.model.ModelClient;
import com.researchos.model.PromptTemplates;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 规则优先、模型有限辅助的任务分类器：
 * 1) 既有 IntentDetector 线索直接映射为任务类型，强线索（选区/写知识/任务状态/对比/文献分析）不调用模型；
 * 2) 规则落到 QA 且命中语义弱信号（多问句/多目标连接词/模糊意图）时，才按配置开关调用模型辅助；
 * 3) 模型只输出 taskType/subTasks/objective，不得决定权限、风险等级、用户确认或工具名；
 * 4) 模型不可用、超时、输出非法或被驳回时回退规则结果，状态记为 DEGRADED 并记录原因。
 */
@Component
public class DefaultTaskClassifier implements TaskClassifier {

    private static final Logger log = LoggerFactory.getLogger(DefaultTaskClassifier.class);

    public static final String SIGNAL_LENGTH = "LENGTH";
    public static final String SIGNAL_MULTI_QUESTION = "MULTI_QUESTION";
    public static final String SIGNAL_MULTI_GOAL = "MULTI_GOAL";
    public static final String SIGNAL_FUZZY_INTENT = "FUZZY_INTENT";

    public static final String COMPLEXITY_SIMPLE = "SIMPLE";
    public static final String COMPLEXITY_MEDIUM = "MEDIUM";
    public static final String COMPLEXITY_COMPLEX = "COMPLEX";

    /** 模型辅助分类可输出的任务类型白名单：入口类与写操作类不得由模型引入 */
    private static final Set<TaskType> MODEL_ALLOWED = EnumSet.of(
            TaskType.QA, TaskType.PAPER_ANALYSIS, TaskType.LITERATURE_REVIEW,
            TaskType.PAPER_COMPARE, TaskType.RESEARCH_EXPLORATION, TaskType.PROJECT_ASSISTANCE);

    private static final List<String> MULTI_GOAL_MARKERS = List.of(
            "并且", "以及", "同时", "另外", "此外", "然后", "接着", "顺便");

    private static final List<String> FUZZY_INTENT_MARKERS = List.of(
            "研究空白", "研究方向", "技术路线", "趋势", "演进", "研究现状", "研究思路", "调研", "探索");

    private static final Map<TaskType, String> DEFAULT_OBJECTIVES = Map.of(
            TaskType.QA, "基于项目证据回答科研问题",
            TaskType.PAPER_ANALYSIS, "对单篇论文进行结构化分析",
            TaskType.LITERATURE_REVIEW, "对多篇文献进行综述归纳",
            TaskType.PAPER_COMPARE, "对论文或方法进行对比",
            TaskType.RESEARCH_EXPLORATION, "探索研究方向或研究空白",
            TaskType.PROJECT_ASSISTANCE, "协助处理项目进展或任务信息",
            TaskType.KNOWLEDGE_OPERATION, "整理并保存科研知识",
            TaskType.DOCUMENT_ACTION, "执行文档处理动作",
            TaskType.SELECTION_ASK, "基于所选原文回答问题");

    private static final int MAX_OBJECTIVE_CHARS = 120;
    private static final int MAX_PROMPT_MESSAGE_CHARS = 800;

    private final TaskClassificationProperties properties;
    private final PromptTemplates promptTemplates;
    private final IntentDetector intentDetector;

    public DefaultTaskClassifier(TaskClassificationProperties properties,
                                 PromptTemplates promptTemplates, IntentDetector intentDetector) {
        this.properties = properties;
        this.promptTemplates = promptTemplates;
        this.intentDetector = intentDetector;
    }

    @Override
    public ClassificationOutcome classify(TaskClassificationRequest request,
                                          TaskClassificationContext context) {
        String message = request.userMessage() == null ? "" : request.userMessage().trim();
        RuleResult rule = ruleClassify(request, message);
        List<String> signals = computeSignals(message);
        String complexity = complexityOf(signals);

        if (rule.decisive() || !hasSemanticSignal(signals)) {
            // 强规则线索或纯简单请求：不调用模型，规则结果即为最终结果
            TaskClassification classification = new TaskClassification(rule.taskType(), List.of(),
                    defaultObjective(rule.taskType()), complexity, ClassificationSource.RULE,
                    ClassificationStatus.SUCCESS, null);
            return new ClassificationOutcome(classification, signals, 0, 0);
        }

        // 需要模型辅助：配置关闭、离线或缺少客户端时标记降级原因
        if (context == null || context.offline() || context.client() == null
                || !properties.isModelAssistEnabled()) {
            return degraded(rule, complexity, signals, DegradedReason.MODEL_DISABLED, 0, 0);
        }

        String prompt = buildPrompt(request, message, rule);
        long startedAt = System.currentTimeMillis();
        String raw;
        try {
            raw = context.client().complete(promptTemplates.taskClassifier(), prompt);
        } catch (RuntimeException ex) {
            log.warn("任务分类模型调用失败，回退规则结果 taskType={} cause={}",
                    rule.taskType(), ex.getMessage());
            return degraded(rule, complexity, signals, DegradedReason.MODEL_ERROR,
                    prompt.length(), 0);
        }
        int completionChars = raw == null ? 0 : raw.length();
        long elapsed = System.currentTimeMillis() - startedAt;
        if (properties.getTimeoutMs() > 0 && elapsed > properties.getTimeoutMs()) {
            log.warn("任务分类模型耗时超限 elapsed={}ms，回退规则结果", elapsed);
            return degraded(rule, complexity, signals, DegradedReason.MODEL_TIMEOUT,
                    prompt.length(), completionChars);
        }

        ModelOutput output = parseModelOutput(raw);
        if (output == null) {
            return degraded(rule, complexity, signals, DegradedReason.INVALID_MODEL_OUTPUT,
                    prompt.length(), completionChars);
        }
        TaskClassification accepted = acceptModelOutput(output, complexity);
        if (accepted == null) {
            return degraded(rule, complexity, signals, DegradedReason.MODEL_OUTPUT_REJECTED,
                    prompt.length(), completionChars);
        }
        return new ClassificationOutcome(accepted, signals, prompt.length(), completionChars);
    }

    /** 规则初判：与现网 IntentDetector 线索一一对应，强线索视为 decisive */
    private RuleResult ruleClassify(TaskClassificationRequest request, String message) {
        if (request.hasSelection() || IntentDetector.SELECTION_ASK.equals(request.agentType())) {
            return new RuleResult(TaskType.SELECTION_ASK, true);
        }
        String clue = request.agentType().isBlank()
                ? intentDetector.detect(message) : request.agentType();
        return switch (clue) {
            case IntentDetector.SELECTION_ASK -> new RuleResult(TaskType.SELECTION_ASK, true);
            case IntentDetector.KNOWLEDGE_WRITE -> new RuleResult(TaskType.KNOWLEDGE_OPERATION, true);
            case IntentDetector.TASK_STATUS -> new RuleResult(TaskType.PROJECT_ASSISTANCE, true);
            case IntentDetector.COMPARE -> new RuleResult(TaskType.PAPER_COMPARE, true);
            case IntentDetector.LITERATURE_ANALYSIS -> new RuleResult(
                    singlePaperScope(request) ? TaskType.PAPER_ANALYSIS : TaskType.LITERATURE_REVIEW,
                    true);
            default -> {
                if (clue.startsWith("DOCUMENT_")) {
                    yield new RuleResult(TaskType.DOCUMENT_ACTION, true);
                }
                yield new RuleResult(TaskType.QA, false);
            }
        };
    }

    private boolean singlePaperScope(TaskClassificationRequest request) {
        return request.paperId() != null || "PAPER".equalsIgnoreCase(request.conversationType());
    }

    /** 复杂度弱信号：四个可配置/可扩展弱信号，触发原因全部记录 */
    List<String> computeSignals(String message) {
        List<String> signals = new ArrayList<>();
        if (message.length() >= Math.max(1, properties.getComplexityCharThreshold())) {
            signals.add(SIGNAL_LENGTH);
        }
        if (questionMarkCount(message) >= 2) {
            signals.add(SIGNAL_MULTI_QUESTION);
        }
        if (containsAny(message, MULTI_GOAL_MARKERS)) {
            signals.add(SIGNAL_MULTI_GOAL);
        }
        if (containsAny(message, FUZZY_INTENT_MARKERS)) {
            signals.add(SIGNAL_FUZZY_INTENT);
        }
        return List.copyOf(signals);
    }

    /** 语义信号（多问句/多目标/模糊意图）才触发模型辅助；仅长度超阈值不算语义复杂 */
    private boolean hasSemanticSignal(List<String> signals) {
        return signals.contains(SIGNAL_MULTI_QUESTION) || signals.contains(SIGNAL_MULTI_GOAL)
                || signals.contains(SIGNAL_FUZZY_INTENT);
    }

    private String complexityOf(List<String> signals) {
        int semantic = 0;
        for (String signal : signals) {
            if (!SIGNAL_LENGTH.equals(signal)) {
                semantic++;
            }
        }
        if (semantic >= 2) {
            return COMPLEXITY_COMPLEX;
        }
        if (semantic == 1 || signals.contains(SIGNAL_LENGTH)) {
            return COMPLEXITY_MEDIUM;
        }
        return COMPLEXITY_SIMPLE;
    }

    private int questionMarkCount(String message) {
        int count = 0;
        for (int i = 0; i < message.length(); i++) {
            char c = message.charAt(i);
            if (c == '?' || c == '？') {
                count++;
            }
        }
        return count;
    }

    private boolean containsAny(String text, List<String> words) {
        for (String word : words) {
            if (text.contains(word)) {
                return true;
            }
        }
        return false;
    }

    private String buildPrompt(TaskClassificationRequest request, String message, RuleResult rule) {
        String clipped = message.length() > MAX_PROMPT_MESSAGE_CHARS
                ? message.substring(0, MAX_PROMPT_MESSAGE_CHARS) : message;
        StringBuilder builder = new StringBuilder();
        builder.append("用户问题：").append(clipped).append('\n');
        builder.append("对话范围：").append(request.conversationType()).append('\n');
        builder.append("规则初判：").append(rule.taskType().name());
        return builder.toString();
    }

    /** 解析模型 JSON：{taskType, subTasks, objective}；结构不合法返回 null */
    private ModelOutput parseModelOutput(String raw) {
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
        if (parsed == null) {
            return null;
        }
        String taskTypeText = stringValue(parsed.get("taskType"));
        if (taskTypeText == null) {
            return null;
        }
        TaskType taskType;
        try {
            taskType = TaskType.valueOf(taskTypeText.toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return null;
        }
        List<TaskType> subTasks = new ArrayList<>();
        Object rawSubTasks = parsed.get("subTasks");
        if (rawSubTasks instanceof List<?> list) {
            for (Object node : list) {
                String text = stringValue(node);
                if (text == null) {
                    continue;
                }
                try {
                    subTasks.add(TaskType.valueOf(text.toUpperCase(java.util.Locale.ROOT)));
                } catch (IllegalArgumentException ex) {
                    // 未知子任务类型：保留给策略校验统一驳回
                    return null;
                }
            }
        }
        return new ModelOutput(taskType, subTasks, stringValue(parsed.get("objective")));
    }

    /** 策略校验：只接受白名单任务类型与合法子任务；违规返回 null 由上层标记 MODEL_OUTPUT_REJECTED */
    private TaskClassification acceptModelOutput(ModelOutput output, String complexity) {
        if (!MODEL_ALLOWED.contains(output.taskType())) {
            log.warn("任务分类模型输出未授权任务类型 {}", output.taskType());
            return null;
        }
        List<TaskType> subTasks = output.subTasks();
        if (subTasks.size() > Math.max(0, properties.getMaxSubTasks())) {
            return null;
        }
        List<TaskType> distinct = subTasks.stream().distinct().toList();
        if (distinct.size() != subTasks.size()) {
            return null;
        }
        for (TaskType sub : distinct) {
            if (!MODEL_ALLOWED.contains(sub) || sub == output.taskType()) {
                return null;
            }
        }
        String objective = output.objective() == null || output.objective().isBlank()
                ? defaultObjective(output.taskType()) : output.objective().trim();
        if (objective.length() > MAX_OBJECTIVE_CHARS) {
            objective = objective.substring(0, MAX_OBJECTIVE_CHARS);
        }
        return new TaskClassification(output.taskType(), distinct, objective, complexity,
                ClassificationSource.MODEL, ClassificationStatus.SUCCESS, null);
    }

    private ClassificationOutcome degraded(RuleResult rule, String complexity, List<String> signals,
                                           DegradedReason reason, int promptChars, int completionChars) {
        TaskClassification classification = new TaskClassification(rule.taskType(), List.of(),
                defaultObjective(rule.taskType()), complexity, ClassificationSource.RULE,
                ClassificationStatus.DEGRADED, reason);
        return new ClassificationOutcome(classification, signals, promptChars, completionChars);
    }

    private String defaultObjective(TaskType taskType) {
        return DEFAULT_OBJECTIVES.getOrDefault(taskType, "回答用户的科研问题");
    }

    private String stringValue(Object value) {
        if (value == null) {
            return null;
        }
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? null : text;
    }

    private record RuleResult(TaskType taskType, boolean decisive) {
    }

    private record ModelOutput(TaskType taskType, List<TaskType> subTasks, String objective) {
    }
}
