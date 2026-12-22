package com.researchos.reference.dto;

import java.util.List;

/**
 * 发起引用论文后台批量下载任务。referenceIds 为本次用户选择的引用文献 ID。
 */
public record ReferenceDownloadBatchRequest(List<Long> referenceIds) {
}
