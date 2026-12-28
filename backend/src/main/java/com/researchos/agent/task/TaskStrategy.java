package com.researchos.agent.task;

/** 任务执行策略：计划模式、证据预算与回答策略的组合。 */
public interface TaskStrategy {
    TaskType taskType();

    PlanMode planMode();

    EvidenceBudgetProfile evidenceProfile();

    AnswerPolicy answerPolicy();
}
