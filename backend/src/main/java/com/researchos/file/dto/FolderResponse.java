package com.researchos.file.dto;

import java.time.LocalDateTime;

/**
 * 文件夹响应（扁平结构，前端自行组树）。
 */
public record FolderResponse(
        Long id,
        Long projectId,
        Long parentId,
        String name,
        Integer sortOrder,
        LocalDateTime createdAt
) {
}
