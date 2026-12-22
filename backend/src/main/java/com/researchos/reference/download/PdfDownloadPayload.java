package com.researchos.reference.download;

/**
 * 通过 HTTP 安全下载得到的 PDF 字节内容（已通过状态码、Content-Type、大小与文件头校验）。
 */
public record PdfDownloadPayload(byte[] content, String contentType, String finalUrl) {
}
