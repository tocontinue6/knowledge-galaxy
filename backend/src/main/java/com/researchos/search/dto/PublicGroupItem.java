package com.researchos.search.dto;

import java.util.List;

/**
 * 公开科研小组响应：仅公开可见且状态为 ACTIVE 的小组。
 */
public record PublicGroupItem(
        Long id,
        String name,
        String description,
        String researchFields,
        List<String> keywords,
        String recruitStatus,
        Integer recruitCount,
        Integer maxMembers,
        String mentorName
) {
}
