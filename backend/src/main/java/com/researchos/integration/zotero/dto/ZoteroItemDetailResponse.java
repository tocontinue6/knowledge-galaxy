package com.researchos.integration.zotero.dto;

import java.util.List;

/**
 * Zotero 条目详情：元数据 + 附件摘要 + 批注数量。
 */
public record ZoteroItemDetailResponse(
        ZoteroItemSummaryResponse item,
        List<ZoteroAttachmentResponse> attachments,
        int annotationCount
) {
}
