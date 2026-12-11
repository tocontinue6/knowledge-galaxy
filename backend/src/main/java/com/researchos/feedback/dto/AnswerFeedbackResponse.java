package com.researchos.feedback.dto;

import java.time.LocalDateTime;

/**
 * 回答反馈响应。
 */
public record AnswerFeedbackResponse(
        Long id,
        Long messageId,
        Long runId,
        String modelName,
        String rating,
        String comment,
        LocalDateTime createdAt
) {
}
