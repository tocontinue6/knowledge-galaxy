package com.researchos.agent.task;

/** 分类状态：SUCCESS=按来源正常完成；DEGRADED=模型辅助不可用或输出被驳回，回退规则结果。 */
public enum ClassificationStatus {
    SUCCESS,
    DEGRADED
}
