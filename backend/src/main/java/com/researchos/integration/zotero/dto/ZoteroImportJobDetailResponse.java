package com.researchos.integration.zotero.dto;

import java.util.List;

/**
 * 导入批次详情：批次状态 + 分页的逐条结果。
 */
public record ZoteroImportJobDetailResponse(
        ZoteroImportJobResponse job,
        List<ZoteroImportJobItemResponse> items,
        long itemTotal,
        int itemPage,
        int itemPageSize
) {
}
