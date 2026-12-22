package com.researchos.integration.zotero.dto;

/**
 * 导入批次内的逐条结果：状态、错误码/说明与对应内部论文 ID。
 */
public record ZoteroImportJobItemResponse(
        Long id,
        String externalKey,
        String itemType,
        String title,
        String status,
        String errorCode,
        String errorMessage,
        Long paperId
) {
}
