package com.researchos.literature.dto;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 全局文献条目，projectCount 表示该文献关联的用户项目数。
 */
public record GlobalPaperItem(
        Long id,
        String title,
        List<String> authors,
        Integer publicationYear,
        String journal,
        String parseStatus,
        Integer pageCount,
        Long projectCount,
        String metadataSource,
        LocalDateTime createdAt
) {
}
