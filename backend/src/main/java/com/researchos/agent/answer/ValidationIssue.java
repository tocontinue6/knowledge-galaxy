package com.researchos.agent.answer;

/** 校验问题记录：code 为稳定枚举字符串，target 指向 citations[i] / claims[i] / answer。 */
public record ValidationIssue(String code, ValidationSeverity severity, String target, String message) {
}
