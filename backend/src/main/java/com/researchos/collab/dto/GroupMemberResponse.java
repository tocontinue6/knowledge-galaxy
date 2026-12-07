package com.researchos.collab.dto;

import java.time.LocalDateTime;

/**
 * 小组成员。displayName 来自 sys_user，便于前端直接展示。
 */
public record GroupMemberResponse(
        Long id,
        Long groupId,
        Long userId,
        String displayName,
        String memberRole,
        String status,
        LocalDateTime joinedAt
) {
}
