package com.researchos.projectgraph.dto;

import java.time.LocalDateTime;

/** 项目知识库积累统计与项目图谱摘要。 */
public record KnowledgeBaseOverviewResponse(
        int paperTotal,
        int parsedCount,
        int extractedCount,
        int extractingCount,
        int knowledgeCount,
        int approvedCount,
        int pendingCount,
        int formalGraphPaperCount,
        String knowledgeStatus,
        GraphSummary graph) {

    public record GraphSummary(
            Long graphId,
            String name,
            String status,
            Long publishedVersionId,
            Integer publishedVersionNo,
            LocalDateTime publishedAt,
            Long draftVersionId,
            Integer draftVersionNo,
            String updateStatus,
            int newPaperCount) {
    }
}
