package com.researchos.literature.dto;

import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 更新项目内的阅读属性：阅读状态、标签、收藏、阅读进度。
 * 这些都挂在关联表上，不影响其他项目。
 */
public record ProjectPaperUpdateRequest(
        String readingStatus,

        @Size(max = 20, message = "标签最多 20 个")
        List<@Size(max = 32, message = "单个标签不超过 32 字") String> tags,

        Boolean isFavorite,
        Integer lastReadPage
) {
}
