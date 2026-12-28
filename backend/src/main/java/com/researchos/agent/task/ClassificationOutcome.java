package com.researchos.agent.task;

import java.util.List;

/**
 * 分类结果与观测信息：triggerSignals 记录复杂度弱信号触发原因，
 * promptChars/completionChars 用于模型用量记账（未调用模型时为 0）。
 */
public record ClassificationOutcome(
        TaskClassification classification,
        List<String> triggerSignals,
        int promptChars,
        int completionChars) {

    public ClassificationOutcome {
        triggerSignals = triggerSignals == null ? List.of() : List.copyOf(triggerSignals);
    }
}
