package com.researchos.share.dto;

import java.time.LocalDateTime;

/**
 * 定向分享详情。snapshot 为分享时刻的资源摘要（对象形式），
 * expired 由 expiresAt 与当前时间比较得出，revoked 表示已被发起人撤销。
 */
public record ShareResponse(
        Long id,
        Long ownerId,
        String ownerName,
        String resourceType,
        Long resourceId,
        String resourceTitle,
        Long targetUserId,
        String targetUserName,
        String permission,
        String note,
        Object snapshot,
        LocalDateTime expiresAt,
        boolean expired,
        boolean revoked,
        LocalDateTime createdAt
) {
}
