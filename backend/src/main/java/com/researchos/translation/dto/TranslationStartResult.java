package com.researchos.translation.dto;

/**
 * 发起或续译的回执：cached 为真表示命中已有译文，未新建任务与运行。
 */
public record TranslationStartResult(
        Long translationId,
        Long runId,
        Long taskId,
        boolean cached,
        String status
) {
}
