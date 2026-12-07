package com.researchos.collab.dto;

import java.util.List;

/**
 * 公告已读统计：readCount 为已读人数，unreadCount 为尚未标记已读的现任成员数。
 */
public record AnnouncementReadStatusResponse(
        Long announcementId,
        long readCount,
        long unreadCount,
        long totalMembers,
        List<AnnouncementReaderResponse> readers
) {
}
