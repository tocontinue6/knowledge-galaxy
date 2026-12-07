package com.researchos.collab.dto;

import java.time.LocalDateTime;

/**
 * 公告已读成员明细，导师查看已读情况时使用。
 */
public record AnnouncementReaderResponse(
        Long userId,
        String displayName,
        LocalDateTime readAt
) {
}
