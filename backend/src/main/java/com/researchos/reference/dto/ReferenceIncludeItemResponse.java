package com.researchos.reference.dto;

/**
 * 单个候选论文确认纳入结果。
 * status: INCLUDED（已下载/解析并纳入）、ALREADY_INCLUDED（此前已纳入）、DUPLICATE_REUSED（复用项目已有论文）、
 * DOWNLOADING（已获取全文，等待后台解析后自动纳入）、DOWNLOAD_FAILED（获取全文失败）、
 * FAILED（校验失败或业务规则不允许）。
 */
public record ReferenceIncludeItemResponse(
        Long referenceId,
        String title,
        String status,
        Long paperId,
        Long fileId,
        String downloadStatus,
        String message) {
}
