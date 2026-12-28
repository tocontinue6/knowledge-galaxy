package com.researchos.agent.task;

/** 任务策略解析：按任务类型返回计划模式、证据预算、回答策略与服务端执行策略。 */
public interface TaskStrategyResolver {

    TaskStrategy resolve(TaskClassification classification);

    TaskPolicy taskPolicy(TaskType taskType);

    ExecutionPolicy executionPolicy(TaskType taskType);

    AnswerPolicy answerPolicy(TaskType taskType);

    EvidenceBudgetProfile evidenceProfile(TaskType taskType);
}
