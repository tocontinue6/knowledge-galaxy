package com.researchos.literature.dto;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 文献详情。pageCount / chunkCount 为解析结果，parseStatus 见 Paper 注释；
 * fileType 为 PDF / DOCX，前端据此选择阅读器。
 */
public record PaperResponse(
        Long id,
        Long fileId,
        String fileType,
        String title,
        List<String> authors,
        String abstractText,
        List<String> keywords,
        Integer publicationYear,
        String journal,
        String doi,
        String language,
        String parseStatus,
        Integer pageCount,
        Integer chunkCount,
        String metadataSource,
        LocalDateTime createdAt
) {
}
