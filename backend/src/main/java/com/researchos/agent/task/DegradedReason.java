package com.researchos.agent.task;

/** 模型辅助分类降级原因；仅描述增强能力未生效的原因，不代表任务分类失败。 */
public enum DegradedReason {
    MODEL_DISABLED,
    MODEL_TIMEOUT,
    MODEL_ERROR,
    INVALID_MODEL_OUTPUT,
    MODEL_OUTPUT_REJECTED
}
