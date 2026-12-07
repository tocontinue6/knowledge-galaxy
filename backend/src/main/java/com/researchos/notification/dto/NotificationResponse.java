package com.researchos.notification.dto;

import java.time.LocalDateTime;

/**
 * 通知响应体。read 为布尔语义，前端不需要再判断数字。
 */
public record NotificationResponse(
        Long id,
        String notifyType,
        String title,
        String content,
        String businessType,
        Long businessId,
        boolean read,
        LocalDateTime createdAt
) {
}
