package com.researchos.papergraph.mainline.dto;

import java.time.LocalDateTime;

/** 研究主线版本摘要，用于版本列表与恢复旧版本 */
public record PaperMainlineVersionItem(
        Long id,
        Integer versionNo,
        String status,
        Long sourceFormalId,
        Integer sourceFormalRevision,
        LocalDateTime sourceFormalUpdatedAt,
        String modelName,
        boolean editedByUser,
        int nodeCount,
        int edgeCount,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        String errorMessage) {
}
