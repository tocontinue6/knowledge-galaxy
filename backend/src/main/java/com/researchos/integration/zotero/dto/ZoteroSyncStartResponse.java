package com.researchos.integration.zotero.dto;

/**
 * 手动增量同步回执：异步任务 ID（进度与结果通过连接列表的最近同步状态查看）。
 */
public record ZoteroSyncStartResponse(Long taskId) {
}
