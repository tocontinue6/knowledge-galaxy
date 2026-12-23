package com.researchos.literature.dto;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 项目视角的文献条目：文献元数据 + 关联属性（阅读状态、标签、收藏、进度）。
 */
public record ProjectPaperItem(
        Long linkId,
        Long paperId,
        String title,
        List<String> authors,
        Integer publicationYear,
        String journal,
        String doi,
        String parseStatus,
        Integer pageCount,
        String readingStatus,
        List<String> tags,
        Boolean isFavorite,
        Integer lastReadPage,
        LocalDateTime addedAt,
        Long fileId,
        Long folderId
) {
}
