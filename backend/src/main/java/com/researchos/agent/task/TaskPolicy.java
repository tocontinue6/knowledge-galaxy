package com.researchos.agent.task;

/**
 * 任务策略（服务端计算）：原文证据要求、图谱证据使用方式、是否允许部分回答与输出格式。
 * 模型分类结果不参与本策略的决策。
 */
public record TaskPolicy(
        boolean requiresOriginalEvidence,
        boolean allowsGraphEvidence,
        boolean allowsPartialAnswer,
        String outputFormat) {

    public static final String OUTPUT_ANSWER_JSON = "ANSWER_JSON";

    /** QA 默认策略：要求原文证据、图谱作辅助线索、允许部分回答 */
    public static final TaskPolicy QA_DEFAULT =
            new TaskPolicy(true, true, true, OUTPUT_ANSWER_JSON);
}
