package com.researchos.agent.task;

import java.util.List;

/**
 * 任务分类结果：只描述用户意图理解，不包含权限、风险等级、用户确认要求或工具名。
 * 这些执行约束由服务端 {@link TaskPolicy} / {@link ExecutionPolicy} 计算。
 */
public record TaskClassification(
        TaskType taskType,
        List<TaskType> subTasks,
        String objective,
        String complexity,
        ClassificationSource source,
        ClassificationStatus status,
        DegradedReason degradedReason) {

    public TaskClassification {
        subTasks = subTasks == null ? List.of() : List.copyOf(subTasks);
        objective = objective == null ? "" : objective;
        complexity = complexity == null ? "MEDIUM" : complexity;
        source = source == null ? ClassificationSource.RULE : source;
        status = status == null ? ClassificationStatus.SUCCESS : status;
    }
}
