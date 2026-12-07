package com.researchos.collab.dto;

import java.time.LocalDateTime;

/**
 * 小组公告。pinned 为 true 时置顶展示；
 * readByMe 表示当前用户是否已读，readCount 为已读人数。
 */
public record AnnouncementResponse(
        Long id,
        Long groupId,
        String title,
        String content,
        boolean pinned,
        Long publishedBy,
        String publishedByName,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        boolean readByMe,
        long readCount
) {
}
