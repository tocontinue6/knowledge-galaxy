package com.researchos.integration.zotero.dto;

/**
 * Zotero 附件摘要：contentType 为 application/pdf 表示 PDF 附件；linkMode 区分云端文件与链接文件。
 */
public record ZoteroAttachmentResponse(
        String key,
        String title,
        String contentType,
        String linkMode
) {
}
