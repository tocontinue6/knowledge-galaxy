package com.researchos.project.dto;

import java.time.LocalDateTime;

/**
 * 项目概览：基础信息 + 各业务对象计数，用于工作台首屏。
 */
public record ProjectOverviewResponse(
        Long id,
        String name,
        String status,
        String researchField,
        LocalDateTime createdAt,
        long fileCount,
        long paperCount,
        long knowledgeCount,
        long conversationCount,
        long pendingTaskCount
) {
}
