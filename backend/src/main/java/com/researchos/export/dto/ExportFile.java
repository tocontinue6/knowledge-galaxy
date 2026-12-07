package com.researchos.export.dto;

/**
 * 已渲染完成的导出文件：文件名、Content-Type 与字节内容。
 */
public record ExportFile(
        String fileName,
        String contentType,
        byte[] content
) {
}
