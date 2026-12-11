package com.researchos.feedback.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 回答反馈请求：rating 仅允许 GOOD / BAD，comment 可选。
 */
public record AnswerFeedbackRequest(
        @NotBlank @Pattern(regexp = "GOOD|BAD", message = "rating 仅支持 GOOD / BAD") String rating,
        @Size(max = 500) String comment
) {
}
