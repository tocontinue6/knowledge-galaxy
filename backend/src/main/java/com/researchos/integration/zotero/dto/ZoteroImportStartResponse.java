package com.researchos.integration.zotero.dto;

/**
 * 创建导入任务回执：批次 ID 与异步任务 ID。
 */
public record ZoteroImportStartResponse(Long jobId, Long taskId) {
}
