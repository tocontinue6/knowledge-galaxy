package com.researchos.collab.dto;

import java.time.LocalDateTime;

/**
 * 退出申请详情。groupName 供「我的退出申请」跨小组列表展示。
 */
public record GroupExitRequestResponse(
        Long id,
        Long groupId,
        String groupName,
        Long userId,
        String userName,
        String reason,
        String status,
        Long reviewedBy,
        LocalDateTime reviewedAt,
        String rejectReason,
        LocalDateTime createdAt
) {
}
