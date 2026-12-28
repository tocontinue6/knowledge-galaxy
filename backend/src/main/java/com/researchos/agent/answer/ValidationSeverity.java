package com.researchos.agent.answer;

/** 校验问题严重级：DROP=丢弃该引用/断言；DOWNGRADE=降级断言类型；WARN=仅告警；INFO=记录。 */
public enum ValidationSeverity {
    INFO,
    WARN,
    DROP,
    DOWNGRADE
}
