package com.researchos.collab.dto;

import java.time.LocalDateTime;

/**
 * 小组讨论条目。userName 来自 sys_user。
 */
public record DiscussionResponse(
        Long id,
        Long groupId,
        Long paperId,
        Long userId,
        String userName,
        Long parentId,
        String content,
        LocalDateTime createdAt
) {
}
