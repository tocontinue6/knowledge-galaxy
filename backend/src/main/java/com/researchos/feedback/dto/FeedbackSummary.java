package com.researchos.feedback.dto;

/**
 * 会话内已评价消息摘要：前端加载消息时回填点赞/点踩状态。
 */
public record FeedbackSummary(
        Long messageId,
        String rating
) {
}
