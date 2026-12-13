package com.researchos.graph.dto;

import java.util.List;

/**
 * 跨论文探索中的一篇论文及其全部匹配记录。
 */
public record CrossPaperItemResponse(
        Long paperId,
        String title,
        Integer publicationYear,
        List<CrossPaperMatchResponse> matches
) {
}
