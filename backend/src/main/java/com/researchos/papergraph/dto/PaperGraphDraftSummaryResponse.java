package com.researchos.papergraph.dto;

import java.time.LocalDateTime;

/**
 * 单篇论文图谱草稿列表项。
 */
public record PaperGraphDraftSummaryResponse(
        Long id,
        Long projectId,
        Long paperId,
        Long taskId,
        String status,
        String currentStage,
        String modelName,
        boolean editedByUser,
        Long approvedFormalId,
        Long approvedBy,
        LocalDateTime approvedAt,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        int nodeCount,
        int relationCount,
        int evidenceCount) {
}
