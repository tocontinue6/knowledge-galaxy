package com.researchos.file.dto;

import java.time.LocalDateTime;

/**
 * 文件响应。processStatus 见 StoredFile 注释。
 */
public record FileResponse(
        Long id,
        Long projectId,
        Long folderId,
        String fileName,
        String fileType,
        Long fileSize,
        String processStatus,
        String source,
        Integer pageCount,
        String errorMessage,
        LocalDateTime createdAt
) {
}
