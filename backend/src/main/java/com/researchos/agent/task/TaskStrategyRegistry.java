package com.researchos.agent.task;

import com.researchos.agent.evidence.EvidenceProperties;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.Map;

/**
 * 任务策略注册表：按任务类型映射计划模式、证据预算、回答策略与执行控制策略。
 * 第一期策略值与现网行为一一对应，不改变既有规划主链路：
 * 仅 PAPER_COMPARE / PAPER_ANALYSIS / LITERATURE_REVIEW 强制规则计划（对应现网 COMPARE / LITERATURE_ANALYSIS），
 * 其余常规任务模型计划优先；选区与文档动作走专用流程。
 */
@Component
public class TaskStrategyRegistry implements TaskStrategyResolver {

    private final EvidenceProperties evidenceProperties;
    private final Map<TaskType, TaskPolicy> taskPolicies = new EnumMap<>(TaskType.class);
    private final Map<TaskType, ExecutionPolicy> executionPolicies = new EnumMap<>(TaskType.class);
    private final Map<TaskType, AnswerPolicy> answerPolicies = new EnumMap<>(TaskType.class);
    private final Map<TaskType, PlanMode> planModes = new EnumMap<>(TaskType.class);

    public TaskStrategyRegistry(EvidenceProperties evidenceProperties) {
        this.evidenceProperties = evidenceProperties;
        TaskPolicy originalRequired = new TaskPolicy(true, true, true, TaskPolicy.OUTPUT_ANSWER_JSON);
        TaskPolicy projectAssistance = new TaskPolicy(false, true, true, TaskPolicy.OUTPUT_ANSWER_JSON);
        TaskPolicy noGraph = new TaskPolicy(true, false, true, TaskPolicy.OUTPUT_ANSWER_JSON);
        for (TaskType type : TaskType.values()) {
            taskPolicies.put(type, originalRequired);
            executionPolicies.put(type, ExecutionPolicy.READ_ONLY);
            answerPolicies.put(type, new AnswerPolicy(false, AnswerPolicy.CURRENT_MAX_CITATIONS));
            planModes.put(type, PlanMode.MODEL_FIRST);
        }
        taskPolicies.put(TaskType.PROJECT_ASSISTANCE, projectAssistance);
        taskPolicies.put(TaskType.DOCUMENT_ACTION, noGraph);
        taskPolicies.put(TaskType.SELECTION_ASK, noGraph);

        executionPolicies.put(TaskType.KNOWLEDGE_OPERATION, ExecutionPolicy.CONFIRMED_WRITE);
        // HYPOTHESIS 由回答策略控制：探索任务默认允许，其余任务默认关闭
        answerPolicies.put(TaskType.RESEARCH_EXPLORATION, new AnswerPolicy(true, AnswerPolicy.CURRENT_MAX_CITATIONS));

        planModes.put(TaskType.PAPER_COMPARE, PlanMode.RULE_ONLY);
        planModes.put(TaskType.PAPER_ANALYSIS, PlanMode.RULE_ONLY);
        planModes.put(TaskType.LITERATURE_REVIEW, PlanMode.RULE_ONLY);
        planModes.put(TaskType.SELECTION_ASK, PlanMode.RULE_ONLY);
        planModes.put(TaskType.DOCUMENT_ACTION, PlanMode.RULE_ONLY);
    }

    @Override
    public TaskStrategy resolve(TaskClassification classification) {
        TaskType type = classification == null || classification.taskType() == null
                ? TaskType.QA : classification.taskType();
        return new Strategy(type, planModes.getOrDefault(type, PlanMode.MODEL_FIRST),
                evidenceProfile(type), answerPolicy(type));
    }

    @Override
    public TaskPolicy taskPolicy(TaskType taskType) {
        return taskPolicies.getOrDefault(taskType, TaskPolicy.QA_DEFAULT);
    }

    @Override
    public ExecutionPolicy executionPolicy(TaskType taskType) {
        return executionPolicies.getOrDefault(taskType, ExecutionPolicy.READ_ONLY);
    }

    @Override
    public AnswerPolicy answerPolicy(TaskType taskType) {
        return answerPolicies.getOrDefault(taskType,
                new AnswerPolicy(false, AnswerPolicy.CURRENT_MAX_CITATIONS));
    }

    /**
     * 证据预算档案：一期所有任务共用现网字符预算（QA 默认档案 = 现网值），
     * 后续按任务差异化只改此处的预算构造，不复制第二套融合算法。
     */
    @Override
    public EvidenceBudgetProfile evidenceProfile(TaskType taskType) {
        TaskType type = taskType == null ? TaskType.QA : taskType;
        return new EvidenceBudgetProfile(type.name(),
                evidenceProperties.getTotalChars(),
                evidenceProperties.getChunkChars(),
                evidenceProperties.getRelationChars(),
                evidenceProperties.getKnowledgeChars(),
                evidenceProperties.getRelationEvidenceChars(),
                evidenceProperties.getMinHits(),
                evidenceProperties.getMinScore());
    }

    private record Strategy(TaskType taskType, PlanMode planMode,
                            EvidenceBudgetProfile evidenceProfile,
                            AnswerPolicy answerPolicy) implements TaskStrategy {
    }
}
