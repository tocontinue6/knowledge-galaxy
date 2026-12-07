package com.researchos.collab.dto;

import java.time.LocalDateTime;

/**
 * 小组共享文献。paperTitle 来自文献表，sharedByName 来自 sys_user。
 */
public record GroupPaperResponse(
        Long id,
        Long groupId,
        Long paperId,
        String paperTitle,
        Long sharedBy,
        String sharedByName,
        String note,
        LocalDateTime createdAt
) {
}
