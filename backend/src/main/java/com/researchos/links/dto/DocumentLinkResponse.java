package com.researchos.links.dto;

import java.time.LocalDateTime;

/**
 * 文献内链接视图：URL 与 DOI 可能只填其一，rawText 保留原句便于核对。
 */
public record DocumentLinkResponse(
        Long id,
        Long paperId,
        String linkType,
        String url,
        String doi,
        String title,
        Integer sourcePage,
        String rawText,
        LocalDateTime createdAt
) {
}
