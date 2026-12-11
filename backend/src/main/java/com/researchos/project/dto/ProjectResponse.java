package com.researchos.project.dto;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 项目响应。
 */
public record ProjectResponse(
        Long id,
        String name,
        String description,
        String researchField,
        /** 项目默认模型；null 表示未设置 */
        Long defaultModelProfileId,
        String status,
        LocalDate startDate,
        LocalDate endDate,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        Integer version
) {
}
