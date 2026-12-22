package com.researchos.integration.zotero.dto;

import java.util.List;

/**
 * Zotero 条目摘要：用于库浏览列表展示，不包含附件与批注明细。
 */
public record ZoteroItemSummaryResponse(
        String key,
        String title,
        String itemType,
        List<String> creators,
        String year,
        String publicationTitle,
        String doi
) {
}
