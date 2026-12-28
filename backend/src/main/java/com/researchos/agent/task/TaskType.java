package com.researchos.agent.task;

/**
 * 科研 Agent 任务类型（服务端枚举）。分类器与模型输出必须命中本枚举，否则回退规则结果。
 */
public enum TaskType {
    QA,
    PAPER_ANALYSIS,
    LITERATURE_REVIEW,
    PAPER_COMPARE,
    RESEARCH_EXPLORATION,
    PROJECT_ASSISTANCE,
    KNOWLEDGE_OPERATION,
    DOCUMENT_ACTION,
    SELECTION_ASK
}
