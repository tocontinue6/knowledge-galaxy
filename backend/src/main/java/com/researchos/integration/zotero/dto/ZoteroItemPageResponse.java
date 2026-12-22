package com.researchos.integration.zotero.dto;

import java.util.List;

/**
 * Zotero 条目分页结果：page 从 1 开始，total 为远端条目总数。
 */
public record ZoteroItemPageResponse(
        List<ZoteroItemSummaryResponse> items,
        int page,
        int pageSize,
        int total
) {
}
