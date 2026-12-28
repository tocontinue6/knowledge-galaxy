package com.researchos.agent.task;

/**
 * 回答策略（服务端控制）：是否允许假设型断言与引用数量上限。
 * 引用上限一期保持现网 3 条，放宽需单独评估后再改。
 */
public record AnswerPolicy(boolean allowHypothesis, int maxCitations) {

    public static final int CURRENT_MAX_CITATIONS = 3;
}
