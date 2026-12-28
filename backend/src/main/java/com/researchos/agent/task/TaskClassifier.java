package com.researchos.agent.task;

/** 任务分类器：规则优先，复杂/模糊/多目标请求可由模型有限辅助（受配置开关控制）。 */
public interface TaskClassifier {
    ClassificationOutcome classify(TaskClassificationRequest request,
                                   TaskClassificationContext context);
}
