package com.researchos.papergraph.dto;

import java.time.LocalDateTime;

/**
 * 图谱修改记录项（正式图谱编辑、整图审核、草稿编辑）。
 */
public record PaperGraphChangeLogResponse(
        Long id,
        Long draftId,
        Long formalId,
        String targetScope,
        String targetType,
        Long targetId,
        String action,
        String summary,
        Object before,
        Object after,
        Long actorId,
        LocalDateTime createdAt) {
}
